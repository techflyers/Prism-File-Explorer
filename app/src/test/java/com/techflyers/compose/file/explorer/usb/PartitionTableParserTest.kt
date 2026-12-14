package com.techflyers.compose.file.explorer.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PartitionTableParserTest {

    private fun makeNtfsVbr(): ByteArray {
        val sec = ByteArray(512)
        sec[0] = 0xEB.toByte()
        sec[1] = 0x52
        sec[2] = 0x90.toByte()
        "NTFS    ".toByteArray(Charsets.US_ASCII).copyInto(sec, 3)
        sec[510] = 0x55
        sec[511] = 0xAA.toByte()
        return sec
    }

    private fun makeExfatVbr(): ByteArray {
        val sec = ByteArray(512)
        sec[0] = 0xEB.toByte()
        sec[1] = 0x76
        sec[2] = 0x90.toByte()
        "EXFAT   ".toByteArray(Charsets.US_ASCII).copyInto(sec, 3)
        sec[510] = 0x55
        sec[511] = 0xAA.toByte()
        return sec
    }

    private fun makeFat32Vbr(): ByteArray {
        val sec = ByteArray(512)
        sec[0] = 0xEB.toByte()
        sec[1] = 0x58
        sec[2] = 0x90.toByte()
        val bb = ByteBuffer.wrap(sec).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(11, 512) // bytesPerSector
        sec[13] = 8 // sectorsPerCluster
        bb.putShort(14, 32) // reservedSectors
        sec[16] = 2 // numFats
        bb.putShort(17, 0) // rootEntCnt == 0 for FAT32
        bb.putShort(22, 0) // fatSz16 == 0 for FAT32
        bb.putInt(36, 1024) // fatSz32
        "FAT32   ".toByteArray(Charsets.US_ASCII).copyInto(sec, 82)
        sec[510] = 0x55
        sec[511] = 0xAA.toByte()
        return sec
    }

    @Test
    fun parsesSuperfloppyNtfs() {
        val sectors = mapOf(0L to makeNtfsVbr())
        val parts = PartitionTableParser.parsePartitions(1_000_000L, 512) { sectors[it] }
        assertEquals(1, parts.size)
        assertEquals(0L, parts[0].startLba)
        assertEquals(1_000_000L, parts[0].sectorCount)
        assertEquals(UsbFileSystemType.NTFS, parts[0].fileSystemType)
    }

    @Test
    fun parsesSuperfloppyExfatAndFat32() {
        val exfatParts = PartitionTableParser.parsePartitions(500_000L, 512) {
            if (it == 0L) makeExfatVbr() else null
        }
        assertEquals(1, exfatParts.size)
        assertEquals(UsbFileSystemType.EXFAT, exfatParts[0].fileSystemType)

        val fat32Parts = PartitionTableParser.parsePartitions(500_000L, 512) {
            if (it == 0L) makeFat32Vbr() else null
        }
        assertEquals(1, fat32Parts.size)
        assertEquals(UsbFileSystemType.FAT32, fat32Parts[0].fileSystemType)
    }

    @Test
    fun parsesMbrWithMultiplePartitionsIncludingNtfsAndExtended() {
        val mbr = ByteArray(512)
        val bb = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)
        // Entry 0: FAT32 at LBA 2048, 100000 sectors
        mbr[446 + 4] = 0x0C
        bb.putInt(446 + 8, 2048)
        bb.putInt(446 + 12, 100_000)
        // Entry 1: NTFS at LBA 102048, 200000 sectors
        mbr[462 + 4] = 0x07
        bb.putInt(462 + 8, 102_048)
        bb.putInt(462 + 12, 200_000)
        // Entry 2: Extended (0x0F) at LBA 302048
        mbr[478 + 4] = 0x0F
        bb.putInt(478 + 8, 302_048)
        bb.putInt(478 + 12, 100_000)
        mbr[510] = 0x55
        mbr[511] = 0xAA.toByte()

        val ebr = ByteArray(512)
        val ebb = ByteBuffer.wrap(ebr).order(ByteOrder.LITTLE_ENDIAN)
        ebr[446 + 4] = 0x07
        ebb.putInt(446 + 8, 63)
        ebb.putInt(446 + 12, 50_000)
        ebr[510] = 0x55
        ebr[511] = 0xAA.toByte()

        val sectors = mapOf(
            0L to mbr,
            2048L to makeFat32Vbr(),
            102_048L to makeNtfsVbr(),
            302_048L to ebr,
            (302_048L + 63L) to makeExfatVbr()
        )

        val parts = PartitionTableParser.parsePartitions(1_000_000L, 512) { sectors[it] }
        assertEquals(3, parts.size)
        assertEquals(UsbFileSystemType.FAT32, parts[0].fileSystemType)
        assertEquals(2048L, parts[0].startLba)
        assertEquals(UsbFileSystemType.NTFS, parts[1].fileSystemType)
        assertEquals(102_048L, parts[1].startLba)
        assertEquals(UsbFileSystemType.EXFAT, parts[2].fileSystemType)
        assertEquals(302_111L, parts[2].startLba)
    }

    @Test
    fun parsesGptWithProtectiveMbrAndUtf16Label() {
        val pmbr = ByteArray(512)
        val pbb = ByteBuffer.wrap(pmbr).order(ByteOrder.LITTLE_ENDIAN)
        pmbr[446 + 4] = 0xEE.toByte()
        pbb.putInt(446 + 8, 1)
        pbb.putInt(446 + 12, 999_999)
        pmbr[510] = 0x55
        pmbr[511] = 0xAA.toByte()

        val gptHdr = ByteArray(512)
        "EFI PART".toByteArray(Charsets.US_ASCII).copyInto(gptHdr, 0)
        val hbb = ByteBuffer.wrap(gptHdr).order(ByteOrder.LITTLE_ENDIAN)
        hbb.putLong(72, 2L) // partitionEntryLba
        hbb.putInt(80, 4) // numEntries
        hbb.putInt(84, 128) // entrySize

        val entrySector = ByteArray(512)
        val ebb = ByteBuffer.wrap(entrySector).order(ByteOrder.LITTLE_ENDIAN)
        // Entry 0: Basic Data Partition (non-zero GUID)
        entrySector[0] = 0xA2.toByte()
        entrySector[1] = 0xA0.toByte()
        ebb.putLong(32, 2048L)
        ebb.putLong(40, 502_047L)
        val labelBytes = "My NTFS Stick".toByteArray(Charsets.UTF_16LE)
        labelBytes.copyInto(entrySector, 56)

        // Entry 1: MSR partition (should be skipped)
        val msrBytes = byteArrayOf(
            0x16, 0xE3.toByte(), 0xC9.toByte(), 0xE3.toByte(),
            0x5C, 0x0B, 0xB8.toByte(), 0x4D,
            0x81.toByte(), 0x7D, 0xF9.toByte(), 0x2D, 0xF0.toByte(), 0x02, 0x15, 0xAE.toByte()
        )
        msrBytes.copyInto(entrySector, 128)
        ebb.putLong(128 + 32, 34L)
        ebb.putLong(128 + 40, 2047L)

        val sectors = mapOf(
            0L to pmbr,
            1L to gptHdr,
            2L to entrySector,
            2048L to makeNtfsVbr()
        )

        val parts = PartitionTableParser.parsePartitions(1_000_000L, 512) { sectors[it] }
        assertEquals(1, parts.size)
        assertEquals("My NTFS Stick", parts[0].label)
        assertEquals(2048L, parts[0].startLba)
        assertEquals(500_000L, parts[0].sectorCount)
        assertEquals(UsbFileSystemType.NTFS, parts[0].fileSystemType)
        assertTrue(parts[0].fileSystemType.isSupported)
    }

    @Test
    fun detectsUnsupportedExt4Partition() {
        val mbr = ByteArray(512)
        val bb = ByteBuffer.wrap(mbr).order(ByteOrder.LITTLE_ENDIAN)
        mbr[446 + 4] = 0x83.toByte()
        bb.putInt(446 + 8, 2048)
        bb.putInt(446 + 12, 100_000)
        mbr[510] = 0x55
        mbr[511] = 0xAA.toByte()

        val extSuper = ByteArray(512)
        extSuper[56] = 0x53
        extSuper[57] = 0xEF.toByte()

        val sectors = mapOf(
            0L to mbr,
            2050L to extSuper
        )

        val parts = PartitionTableParser.parsePartitions(500_000L, 512) { sectors[it] }
        assertEquals(1, parts.size)
        assertEquals(UsbFileSystemType.EXT, parts[0].fileSystemType)
        assertEquals(false, parts[0].fileSystemType.isSupported)
    }

    @Test
    fun normalizesUsbPathsCorrectly() {
        assertEquals("/", UsbPartitionVolume.normalizeUsbPath(""))
        assertEquals("/", UsbPartitionVolume.normalizeUsbPath("/"))
        assertEquals("/Docs/File.txt", UsbPartitionVolume.normalizeUsbPath("Docs\\File.txt/"))
        assertEquals("/Videos", UsbPartitionVolume.normalizeUsbPath("/Videos/"))
    }
}
