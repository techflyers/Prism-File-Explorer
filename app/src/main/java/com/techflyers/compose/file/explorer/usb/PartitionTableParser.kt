package com.techflyers.compose.file.explorer.usb

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class UsbFileSystemType(val displayName: String, val isSupported: Boolean) {
    NTFS("NTFS", true),
    EXFAT("exFAT", true),
    FAT32("FAT32", true),
    FAT16("FAT16", true),
    FAT12("FAT12", true),
    EXT("ext2/3/4", false),
    ISO9660("ISO 9660", false),
    UNKNOWN("Unknown", false)
}

data class UsbPartitionInfo(
    val index: Int,
    val startLba: Long,
    val sectorCount: Long,
    val partitionTypeByte: Int,
    val label: String,
    val fileSystemType: UsbFileSystemType
)

/**
 * Pure Kotlin parser for MBR (including extended EBR chains), GPT (EFI PART),
 * and Superfloppy (unpartitioned raw filesystem) block devices.
 */
object PartitionTableParser {

    fun parsePartitions(
        totalSectors: Long,
        sectorSize: Int,
        readSector: (lba: Long) -> ByteArray?
    ): List<UsbPartitionInfo> {
        if (totalSectors <= 0 || sectorSize < 512) return emptyList()
        val lba0 = readSector(0L) ?: return emptyList()
        if (lba0.size < 512) return emptyList()

        // Check for Superfloppy VBR at LBA 0 first when a recognizable filesystem header exists
        val directFs = detectVbrFileSystem(lba0)
        if (directFs != null) {
            return listOf(
                UsbPartitionInfo(
                    index = 0,
                    startLba = 0L,
                    sectorCount = totalSectors,
                    partitionTypeByte = 0,
                    label = "",
                    fileSystemType = directFs
                )
            )
        }

        // Check MBR signature 0x55AA
        val hasBootSig = (lba0[510].toInt() and 0xFF) == 0x55 && (lba0[511].toInt() and 0xFF) == 0xAA
        if (!hasBootSig) {
            return emptyList()
        }

        val mbrEntries = parseMbrEntries(lba0)
        // Check for GPT protective MBR (partition type 0xEE)
        val hasProtectiveGpt = mbrEntries.any { it.type == 0xEE }
        if (hasProtectiveGpt) {
            val gptParts = parseGpt(totalSectors, sectorSize, readSector)
            if (gptParts.isNotEmpty()) return gptParts
        }

        val result = mutableListOf<UsbPartitionInfo>()
        var partIndex = 0
        for (entry in mbrEntries) {
            if (entry.type == 0 || entry.sectorCount <= 0L) continue
            if (entry.type == 0x05 || entry.type == 0x0F || entry.type == 0x85) {
                val logicalParts = parseExtendedPartitions(entry.startLba, totalSectors, readSector)
                for (lp in logicalParts) {
                    val vbr = readSector(lp.first)
                    val fs = probePartitionFs(lp.first, sectorSize, vbr, readSector)
                    result.add(
                        UsbPartitionInfo(
                            index = partIndex++,
                            startLba = lp.first,
                            sectorCount = minOf(lp.second, totalSectors - lp.first),
                            partitionTypeByte = lp.third,
                            label = "",
                            fileSystemType = fs
                        )
                    )
                }
            } else if (entry.startLba < totalSectors) {
                val clampedCount = minOf(entry.sectorCount, totalSectors - entry.startLba)
                val vbr = readSector(entry.startLba)
                val fs = probePartitionFs(entry.startLba, sectorSize, vbr, readSector)
                result.add(
                    UsbPartitionInfo(
                        index = partIndex++,
                        startLba = entry.startLba,
                        sectorCount = clampedCount,
                        partitionTypeByte = entry.type,
                        label = "",
                        fileSystemType = fs
                    )
                )
            }
        }
        return result
    }

    private data class RawMbrEntry(
        val type: Int,
        val startLba: Long,
        val sectorCount: Long
    )

    private fun parseMbrEntries(sector0: ByteArray): List<RawMbrEntry> {
        val list = ArrayList<RawMbrEntry>(4)
        val bb = ByteBuffer.wrap(sector0).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 4) {
            val base = 446 + i * 16
            val type = sector0[base + 4].toInt() and 0xFF
            val startLba = bb.getInt(base + 8).toLong() and 0xFFFFFFFFL
            val count = bb.getInt(base + 12).toLong() and 0xFFFFFFFFL
            list.add(RawMbrEntry(type, startLba, count))
        }
        return list
    }

    private fun parseExtendedPartitions(
        extBaseLba: Long,
        totalSectors: Long,
        readSector: (Long) -> ByteArray?
    ): List<Triple<Long, Long, Int>> {
        val result = mutableListOf<Triple<Long, Long, Int>>()
        val visited = HashSet<Long>()
        var currentEbrLba = extBaseLba
        var steps = 0

        while (currentEbrLba > 0L && currentEbrLba < totalSectors && steps < 64 && visited.add(currentEbrLba)) {
            steps++
            val ebr = readSector(currentEbrLba) ?: break
            if (ebr.size < 512) break
            if ((ebr[510].toInt() and 0xFF) != 0x55 || (ebr[511].toInt() and 0xFF) != 0xAA) break

            val entries = parseMbrEntries(ebr)
            val first = entries[0]
            if (first.type != 0 && first.sectorCount > 0L) {
                val absStart = currentEbrLba + first.startLba
                if (absStart < totalSectors) {
                    result.add(Triple(absStart, first.sectorCount, first.type))
                }
            }
            val next = entries[1]
            if ((next.type == 0x05 || next.type == 0x0F || next.type == 0x85) && next.startLba > 0L) {
                currentEbrLba = extBaseLba + next.startLba
            } else {
                break
            }
        }
        return result
    }

    private fun parseGpt(
        totalSectors: Long,
        sectorSize: Int,
        readSector: (Long) -> ByteArray?
    ): List<UsbPartitionInfo> {
        val hdr = readSector(1L) ?: return emptyList()
        if (hdr.size < 92) return emptyList()
        val sig = String(hdr, 0, 8, Charsets.US_ASCII)
        if (sig != "EFI PART") return emptyList()

        val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
        val partEntryLba = bb.getLong(72)
        val numEntries = bb.getInt(80)
        val entrySize = bb.getInt(84)
        if (partEntryLba <= 0L || numEntries <= 0 || entrySize < 128 || numEntries > 256) {
            return emptyList()
        }

        val entriesPerSector = sectorSize / entrySize
        if (entriesPerSector <= 0) return emptyList()

        val result = mutableListOf<UsbPartitionInfo>()
        var partIdx = 0
        var sectorOffset = -1L
        var sectorBuf: ByteArray? = null

        for (i in 0 until numEntries) {
            val secIdx = i / entriesPerSector
            val inSecOffset = (i % entriesPerSector) * entrySize
            if (secIdx.toLong() != sectorOffset) {
                sectorOffset = secIdx.toLong()
                sectorBuf = readSector(partEntryLba + sectorOffset)
            }
            val buf = sectorBuf ?: break
            if (inSecOffset + 128 > buf.size) break

            // Check if PartitionTypeGUID is all zeros (unused entry)
            var allZero = true
            for (b in 0 until 16) {
                if (buf[inSecOffset + b] != 0.toByte()) {
                    allZero = false
                    break
                }
            }
            if (allZero) continue

            // Skip Microsoft Reserved Partition (GUID: E3C9E316-0B5C-4DB8-817D-F92DF00215AE)
            if (isMsrGuid(buf, inSecOffset)) continue

            val ebb = ByteBuffer.wrap(buf, inSecOffset, entrySize).order(ByteOrder.LITTLE_ENDIAN)
            val firstLba = ebb.getLong(32)
            val lastLba = ebb.getLong(40)
            if (firstLba <= 0L || lastLba < firstLba || firstLba >= totalSectors) continue

            val clampedLast = minOf(lastLba, totalSectors - 1L)
            val sectorCount = clampedLast - firstLba + 1L

            val nameBytes = ByteArray(72)
            System.arraycopy(buf, inSecOffset + 56, nameBytes, 0, 72)
            val partName = String(nameBytes, Charsets.UTF_16LE).trimEnd('\u0000').trim()

            val vbr = readSector(firstLba)
            val fs = probePartitionFs(firstLba, sectorSize, vbr, readSector)

            result.add(
                UsbPartitionInfo(
                    index = partIdx++,
                    startLba = firstLba,
                    sectorCount = sectorCount,
                    partitionTypeByte = 0,
                    label = partName,
                    fileSystemType = fs
                )
            )
        }
        return result
    }

    private fun isMsrGuid(buf: ByteArray, offset: Int): Boolean {
        val msrBytes = byteArrayOf(
            0x16, 0xE3.toByte(), 0xC9.toByte(), 0xE3.toByte(),
            0x5C, 0x0B,
            0xB8.toByte(), 0x4D,
            0x81.toByte(), 0x7D,
            0xF9.toByte(), 0x2D, 0xF0.toByte(), 0x02, 0x15, 0xAE.toByte()
        )
        for (i in 0 until 16) {
            if (buf[offset + i] != msrBytes[i]) return false
        }
        return true
    }

    fun detectVbrFileSystem(sector: ByteArray): UsbFileSystemType? {
        if (sector.size < 512) return null
        val sigOk = (sector[510].toInt() and 0xFF) == 0x55 && (sector[511].toInt() and 0xFF) == 0xAA
        if (!sigOk) return null

        val oem = String(sector, 3, 8, Charsets.US_ASCII)
        if (oem == "NTFS    ") return UsbFileSystemType.NTFS
        if (oem == "EXFAT   ") return UsbFileSystemType.EXFAT

        // Validate BPB fields for FAT12/FAT16/FAT32
        val jump = sector[0].toInt() and 0xFF
        if (jump != 0xEB && jump != 0xE9) return null

        val bb = ByteBuffer.wrap(sector).order(ByteOrder.LITTLE_ENDIAN)
        val bytesPerSec = bb.getShort(11).toInt() and 0xFFFF
        val secPerClus = sector[13].toInt() and 0xFF
        val rsvdSec = bb.getShort(14).toInt() and 0xFFFF
        val numFats = sector[16].toInt() and 0xFF
        val rootEntCnt = bb.getShort(17).toInt() and 0xFFFF
        val fatSz16 = bb.getShort(22).toInt() and 0xFFFF
        val fatSz32 = bb.getInt(36).toLong() and 0xFFFFFFFFL

        val validSecSize = bytesPerSec == 512 || bytesPerSec == 1024 || bytesPerSec == 2048 || bytesPerSec == 4096
        val validClus = secPerClus > 0 && (secPerClus and (secPerClus - 1)) == 0
        if (!validSecSize || !validClus || rsvdSec == 0 || numFats !in 1..2) return null

        val fsType82 = String(sector, 82, 8, Charsets.US_ASCII)
        val fsType54 = String(sector, 54, 8, Charsets.US_ASCII)
        return when {
            fatSz16 == 0 && fatSz32 > 0 && (fsType82 == "FAT32   " || rootEntCnt == 0) -> UsbFileSystemType.FAT32
            fsType54 == "FAT12   " -> UsbFileSystemType.FAT12
            fatSz16 > 0 -> UsbFileSystemType.FAT16
            else -> null
        }
    }

    private fun probePartitionFs(
        startLba: Long,
        sectorSize: Int,
        vbr: ByteArray?,
        readSector: (Long) -> ByteArray?
    ): UsbFileSystemType {
        if (vbr != null) {
            detectVbrFileSystem(vbr)?.let { return it }
        }
        // Check ext2/3/4 superblock magic 0xEF53 at byte offset 1024 + 56 = 1080
        val extByteOffset = 1080
        val extSecIdx = (extByteOffset / sectorSize).toLong()
        val extInSec = extByteOffset % sectorSize
        val extSec = if (extSecIdx == 0L && vbr != null) vbr else readSector(startLba + extSecIdx)
        if (extSec != null && extSec.size >= extInSec + 2) {
            val magic = (extSec[extInSec].toInt() and 0xFF) or ((extSec[extInSec + 1].toInt() and 0xFF) shl 8)
            if (magic == 0xEF53) return UsbFileSystemType.EXT
        }
        // Check ISO9660 primary volume descriptor at byte offset 32768
        val isoByteOffset = 32768
        val isoSecIdx = (isoByteOffset / sectorSize).toLong()
        val isoInSec = isoByteOffset % sectorSize
        val isoSec = readSector(startLba + isoSecIdx)
        if (isoSec != null && isoSec.size >= isoInSec + 6) {
            if (String(isoSec, isoInSec + 1, 5, Charsets.US_ASCII) == "CD001") {
                return UsbFileSystemType.ISO9660
            }
        }
        return UsbFileSystemType.UNKNOWN
    }
}
