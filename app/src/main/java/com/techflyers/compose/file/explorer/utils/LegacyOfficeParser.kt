package com.techflyers.compose.file.explorer.utils

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Pure-JVM parser for legacy binary Office formats (OLE2 / Compound File Binary: `.doc`, `.dot`,
 * `.xls`, `.xlt`, `.ppt`, `.pps`, `.pot`) and OpenDocument spreadsheets/presentations (`.ods`,
 * `.ots`, `.odp`, `.otp`) used by the built-in thumbnail renderer.
 *
 * Intentionally avoids Android-only APIs so every parser can be unit-tested on the host JVM.
 */
object LegacyOfficeParser {

    data class XlsPreview(
        val sheetName: String,
        val rows: List<List<String>>
    )

    data class PptPreview(
        val title: String?,
        val lines: List<String>,
        val embeddedImageBytes: ByteArray? = null
    )

    private const val MAX_PREVIEW_ROWS = 35
    private const val MAX_PREVIEW_COLS = 12
    private const val MAX_PREVIEW_PARAGRAPHS = 40
    private const val MAX_PREVIEW_CHARS = 4_000

    // ── OLE2 / Compound File Binary (MS-CFB) ───────────────────────────────────

    class Ole2CompoundFile private constructor(
        private val data: ByteArray,
        private val sectorSize: Int,
        private val miniSectorSize: Int,
        private val miniStreamCutoff: Int,
        private val fat: IntArray,
        private val miniFat: IntArray,
        private val miniStream: ByteArray,
        private val entries: Map<String, DirEntry>
    ) {
        data class DirEntry(
            val name: String,
            val type: Int,
            val startSector: Int,
            val size: Long
        )

        fun streamNames(): Set<String> = entries.keys

        fun readStream(name: String): ByteArray? {
            val entry = entries[name.lowercase()] ?: return null
            if (entry.type != 2 || entry.size <= 0L) return null
            val cappedSize = entry.size.coerceAtMost(32L * 1024L * 1024L).toInt()
            return if (cappedSize < miniStreamCutoff && miniStream.isNotEmpty()) {
                readChain(miniStream, miniFat, entry.startSector, miniSectorSize, cappedSize, headerOffset = 0)
            } else {
                readChain(data, fat, entry.startSector, sectorSize, cappedSize, headerOffset = sectorSize)
            }
        }

        companion object {
            private val MAGIC = byteArrayOf(
                0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
                0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
            )
            private const val ENDOFCHAIN = -2 // 0xFFFFFFFE
            private const val FREESECT = -1   // 0xFFFFFFFF

            fun parse(bytes: ByteArray): Ole2CompoundFile? {
                if (bytes.size < 512) return null
                for (i in MAGIC.indices) {
                    if (bytes[i] != MAGIC[i]) return null
                }
                val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                val sectorShift = buf.getShort(30).toInt() and 0xFFFF
                val miniSectorShift = buf.getShort(32).toInt() and 0xFFFF
                if (sectorShift != 9 && sectorShift != 12) return null
                val sectorSize = 1 shl sectorShift
                val miniSectorSize = 1 shl miniSectorShift.coerceIn(4, 10)
                if (bytes.size < sectorSize) return null

                val totalFatSectors = buf.getInt(44).coerceIn(0, 65536)
                val firstDirSector = buf.getInt(48)
                val miniStreamCutoff = buf.getInt(56).takeIf { it > 0 } ?: 4096
                val firstMiniFatSector = buf.getInt(60)
                val numMiniFatSectors = buf.getInt(64).coerceIn(0, 65536)
                val firstDifatSector = buf.getInt(68)
                val numDifatSectors = buf.getInt(72).coerceIn(0, 4096)

                // Collect FAT sector numbers from header (109 inline entries) + DIFAT chain.
                val fatSectors = ArrayList<Int>(totalFatSectors.coerceAtLeast(16))
                for (i in 0 until 109) {
                    val s = buf.getInt(76 + i * 4)
                    if (s >= 0) fatSectors.add(s)
                }
                var difatSec = firstDifatSector
                var difatCount = 0
                val entriesPerDifat = (sectorSize / 4) - 1
                while (difatSec >= 0 && difatCount < numDifatSectors && fatSectors.size < totalFatSectors) {
                    val off = sectorOffset(difatSec, sectorSize)
                    if (off + sectorSize > bytes.size) break
                    for (i in 0 until entriesPerDifat) {
                        val s = buf.getInt(off + i * 4)
                        if (s >= 0) fatSectors.add(s)
                    }
                    difatSec = buf.getInt(off + entriesPerDifat * 4)
                    difatCount++
                }

                // Build FAT array.
                val intsPerSector = sectorSize / 4
                val fat = IntArray(fatSectors.size * intsPerSector) { FREESECT }
                for ((idx, sec) in fatSectors.withIndex()) {
                    val off = sectorOffset(sec, sectorSize)
                    if (off < 0 || off + sectorSize > bytes.size) continue
                    for (i in 0 until intsPerSector) {
                        fat[idx * intsPerSector + i] = buf.getInt(off + i * 4)
                    }
                }

                // Read Directory stream.
                val dirBytes = readChain(bytes, fat, firstDirSector, sectorSize, maxBytes = 8 * 1024 * 1024, headerOffset = sectorSize)
                val entries = LinkedHashMap<String, DirEntry>()
                var rootStartSector = ENDOFCHAIN
                var rootSize = 0L

                val dirCount = dirBytes.size / 128
                val dirBuf = ByteBuffer.wrap(dirBytes).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until dirCount) {
                    val base = i * 128
                    val nameLen = (dirBuf.getShort(base + 64).toInt() and 0xFFFF).coerceIn(0, 64)
                    val objType = dirBuf.get(base + 66).toInt() and 0xFF
                    if (objType == 0 || nameLen < 2) continue
                    val rawName = String(dirBytes, base, (nameLen - 2).coerceAtLeast(0), Charsets.UTF_16LE)
                        .trimEnd('\u0000')
                    val startSec = dirBuf.getInt(base + 116)
                    val sizeLow = dirBuf.getInt(base + 120).toLong() and 0xFFFFFFFFL
                    val size = if (sectorSize == 4096) {
                        val sizeHigh = dirBuf.getInt(base + 124).toLong() and 0xFFFFFFFFL
                        (sizeHigh shl 32) or sizeLow
                    } else {
                        sizeLow
                    }
                    if (objType == 5) { // Root Storage Entry
                        rootStartSector = startSec
                        rootSize = size
                    } else if (objType == 2 && rawName.isNotEmpty()) {
                        entries[rawName.lowercase()] = DirEntry(rawName, objType, startSec, size)
                    }
                }

                // Build MiniFAT + MiniStream.
                val miniFatBytes = if (firstMiniFatSector >= 0 && numMiniFatSectors > 0) {
                    readChain(bytes, fat, firstMiniFatSector, sectorSize, numMiniFatSectors * sectorSize, headerOffset = sectorSize)
                } else {
                    ByteArray(0)
                }
                val miniFat = IntArray(miniFatBytes.size / 4)
                if (miniFat.isNotEmpty()) {
                    val mfBuf = ByteBuffer.wrap(miniFatBytes).order(ByteOrder.LITTLE_ENDIAN)
                    for (i in miniFat.indices) miniFat[i] = mfBuf.getInt(i * 4)
                }
                val miniStream = if (rootStartSector >= 0 && rootSize > 0L) {
                    readChain(bytes, fat, rootStartSector, sectorSize, rootSize.coerceAtMost(8L * 1024L * 1024L).toInt(), headerOffset = sectorSize)
                } else {
                    ByteArray(0)
                }

                return Ole2CompoundFile(
                    data = bytes,
                    sectorSize = sectorSize,
                    miniSectorSize = miniSectorSize,
                    miniStreamCutoff = miniStreamCutoff,
                    fat = fat,
                    miniFat = miniFat,
                    miniStream = miniStream,
                    entries = entries
                )
            }

            private fun sectorOffset(sector: Int, sectorSize: Int): Int = (sector + 1) * sectorSize

            private fun readChain(
                source: ByteArray,
                table: IntArray,
                startSector: Int,
                unitSize: Int,
                maxBytes: Int,
                headerOffset: Int
            ): ByteArray {
                if (startSector < 0 || maxBytes <= 0) return ByteArray(0)
                val out = ArrayList<ByteArray>()
                var total = 0
                var current = startSector
                val visited = HashSet<Int>()
                while (current >= 0 && total < maxBytes && visited.add(current)) {
                    val off = headerOffset + current * unitSize
                    if (off < 0 || off >= source.size) break
                    val avail = min(unitSize, min(source.size - off, maxBytes - total))
                    if (avail <= 0) break
                    out.add(source.copyOfRange(off, off + avail))
                    total += avail
                    if (current >= table.size) break
                    val next = table[current]
                    if (next == ENDOFCHAIN || next == FREESECT || next < 0) break
                    current = next
                }
                val result = ByteArray(total)
                var pos = 0
                for (chunk in out) {
                    System.arraycopy(chunk, 0, result, pos, chunk.size)
                    pos += chunk.size
                }
                return result
            }
        }
    }

    // ── Legacy Word (.doc / .dot) ──────────────────────────────────────────────

    fun extractDocParagraphs(bytes: ByteArray): List<String> {
        val ole = Ole2CompoundFile.parse(bytes) ?: return emptyList()
        val wordDoc = ole.readStream("WordDocument") ?: return emptyList()
        if (wordDoc.size < 0x200) return emptyList()

        val fib = ByteBuffer.wrap(wordDoc).order(ByteOrder.LITTLE_ENDIAN)
        val wIdent = fib.getShort(0).toInt() and 0xFFFF
        if (wIdent != 0xA5EC && wIdent != 0xA5DC) {
            return extractFallbackTextRuns(wordDoc)
        }

        val flags = fib.getShort(0x0A).toInt() and 0xFFFF
        val isEncrypted = (flags and 0x0100) != 0
        if (isEncrypted) return emptyList()

        val tableStreamName = if ((flags and 0x0200) != 0) "1Table" else "0Table"
        val tableStream = ole.readStream(tableStreamName)

        val pieceText = if (tableStream != null && wordDoc.size >= 0x1AA) {
            extractDocViaPieceTable(wordDoc, fib, tableStream)
        } else {
            null
        }

        val rawText = if (!pieceText.isNullOrBlank()) pieceText else null
        if (rawText != null) {
            val paragraphs = splitCleanedParagraphs(rawText)
            if (paragraphs.isNotEmpty()) return paragraphs
        }

        return extractFallbackTextRuns(wordDoc)
    }

    private fun extractDocViaPieceTable(wordDoc: ByteArray, fib: ByteBuffer, tableStream: ByteArray): String? {
        // FibRgFcLcb97: fcClx is at offset 0x01A2, lcbClx at 0x01A6.
        val fcClx = fib.getInt(0x01A2)
        val lcbClx = fib.getInt(0x01A6)
        if (fcClx < 0 || lcbClx <= 0 || fcClx + lcbClx > tableStream.size) return null

        var pos = fcClx
        val end = fcClx + lcbClx
        val tBuf = ByteBuffer.wrap(tableStream).order(ByteOrder.LITTLE_ENDIAN)
        while (pos < end) {
            val clxt = tableStream[pos].toInt() and 0xFF
            pos++
            if (clxt == 0x01) { // Prc
                if (pos + 2 > end) return null
                val cbGrpprl = tBuf.getShort(pos).toInt() and 0xFFFF
                pos += 2 + cbGrpprl
            } else if (clxt == 0x02) { // Pcdt
                if (pos + 4 > end) return null
                val lcb = tBuf.getInt(pos)
                pos += 4
                if (lcb <= 4 || pos + lcb > end) return null
                // PlcPcd: (n + 1) CPs (4 bytes each) + n PCDs (8 bytes each) => 4*(n+1) + 8*n = 12*n + 4
                val n = (lcb - 4) / 12
                if (n <= 0) return null
                val pcdBase = pos + (n + 1) * 4
                val sb = StringBuilder()
                val cp1252 = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)
                for (i in 0 until n) {
                    if (sb.length >= MAX_PREVIEW_CHARS) break
                    val cpStart = tBuf.getInt(pos + i * 4)
                    val cpEnd = tBuf.getInt(pos + (i + 1) * 4)
                    val charCount = (cpEnd - cpStart).coerceIn(0, MAX_PREVIEW_CHARS - sb.length)
                    if (charCount <= 0) continue

                    val fcRaw = tBuf.getInt(pcdBase + i * 8 + 2)
                    val isCompressed = (fcRaw and 0x40000000) != 0
                    val fc = fcRaw and 0x3FFFFFFF
                    if (isCompressed) {
                        val byteStart = fc / 2
                        val byteEnd = (byteStart + charCount).coerceAtMost(wordDoc.size)
                        if (byteStart in 0 until byteEnd) {
                            sb.append(String(wordDoc, byteStart, byteEnd - byteStart, cp1252))
                        }
                    } else {
                        val byteStart = fc
                        val byteEnd = (byteStart + charCount * 2).coerceAtMost(wordDoc.size)
                        if (byteStart in 0 until byteEnd) {
                            sb.append(String(wordDoc, byteStart, byteEnd - byteStart, Charsets.UTF_16LE))
                        }
                    }
                }
                return sb.toString()
            } else {
                break
            }
        }
        return null
    }

    private fun extractFallbackTextRuns(bytes: ByteArray): List<String> {
        val sb = StringBuilder()
        var run = StringBuilder()
        var i = 0x200.coerceAtMost(bytes.size)
        while (i + 1 < bytes.size && sb.length < MAX_PREVIEW_CHARS) {
            val ch = ((bytes[i + 1].toInt() and 0xFF) shl 8) or (bytes[i].toInt() and 0xFF)
            if (ch in 0x20..0x7E || ch == 0x0D || ch == 0x0A || ch == 0x09) {
                run.append(ch.toChar())
            } else {
                if (run.length >= 6) {
                    sb.append(run).append('\n')
                }
                run = StringBuilder()
            }
            i += 2
        }
        if (run.length >= 6) sb.append(run)
        return splitCleanedParagraphs(sb.toString())
    }

    private fun splitCleanedParagraphs(raw: String): List<String> {
        val out = ArrayList<String>()
        val cleaned = raw
            .replace('\u0007', '\t') // Word table cell delimiter
            .replace('\u000B', '\n') // Vertical tab
            .replace('\r', '\n')
        for (line in cleaned.split('\n')) {
            val filtered = line.filter { c ->
                c == '\t' || (c.code >= 0x20 && c.code != 0x7F && c !in '\u0001'..'\u001F')
            }.replace('\t', ' ').replace(Regex(" {2,}"), " ").trim()
            if (filtered.isNotEmpty()) {
                out.add(filtered)
                if (out.size >= MAX_PREVIEW_PARAGRAPHS) break
            }
        }
        return out
    }

    // ── Legacy PowerPoint (.ppt / .pps / .pot) ─────────────────────────────────

    fun extractPptPreview(bytes: ByteArray): PptPreview? {
        val ole = Ole2CompoundFile.parse(bytes) ?: return null
        val pptStream = ole.readStream("PowerPoint Document") ?: return null

        val lines = ArrayList<String>()
        val cp1252 = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)
        walkPptRecords(pptStream, 0, pptStream.size, cp1252, lines)

        val embeddedImg = ole.readStream("Pictures")?.let { extractFirstEmbeddedImage(it) }
        if (lines.isEmpty() && embeddedImg == null) return null

        val title = lines.firstOrNull()
        val body = if (lines.size > 1) lines.drop(1) else emptyList()
        return PptPreview(title = title, lines = body, embeddedImageBytes = embeddedImg)
    }

    private fun walkPptRecords(
        stream: ByteArray,
        start: Int,
        end: Int,
        cp1252: Charset,
        out: MutableList<String>
    ) {
        val buf = ByteBuffer.wrap(stream).order(ByteOrder.LITTLE_ENDIAN)
        var pos = start
        while (pos + 8 <= end && out.size < 18) {
            val verInst = buf.getShort(pos).toInt() and 0xFFFF
            val recType = buf.getShort(pos + 2).toInt() and 0xFFFF
            val recLen = buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL
            pos += 8
            if (recLen < 0 || pos + recLen > end) break
            val recEnd = (pos + recLen).toInt()
            val recVer = verInst and 0x0F

            if (recVer == 0x0F) {
                walkPptRecords(stream, pos, recEnd, cp1252, out)
            } else if (recType == 0x0FA0) { // TextCharsAtom (UTF-16LE)
                val text = String(stream, pos, recEnd - pos, Charsets.UTF_16LE)
                addPptLines(text, out)
            } else if (recType == 0x0FA8) { // TextBytesAtom (8-bit)
                val text = String(stream, pos, recEnd - pos, cp1252)
                addPptLines(text, out)
            }
            pos = recEnd
        }
    }

    private fun addPptLines(raw: String, out: MutableList<String>) {
        for (part in raw.replace('\r', '\n').split('\n')) {
            val clean = part.filter { it.code >= 0x20 }.trim()
            if (clean.isNotEmpty() && !out.contains(clean)) {
                out.add(clean)
                if (out.size >= 18) return
            }
        }
    }

    private fun extractFirstEmbeddedImage(picturesStream: ByteArray): ByteArray? {
        // Scan for PNG or JPEG signatures inside the Pictures stream.
        val maxScan = picturesStream.size.coerceAtMost(4 * 1024 * 1024)
        for (i in 0 until maxScan - 8) {
            // PNG header: 89 50 4E 47 0D 0A 1A 0A
            if (picturesStream[i] == 0x89.toByte() &&
                picturesStream[i + 1] == 0x50.toByte() &&
                picturesStream[i + 2] == 0x4E.toByte() &&
                picturesStream[i + 3] == 0x47.toByte()
            ) {
                return picturesStream.copyOfRange(i, picturesStream.size)
            }
            // JPEG header: FF D8 FF
            if (picturesStream[i] == 0xFF.toByte() &&
                picturesStream[i + 1] == 0xD8.toByte() &&
                picturesStream[i + 2] == 0xFF.toByte()
            ) {
                return picturesStream.copyOfRange(i, picturesStream.size)
            }
        }
        return null
    }

    // ── Legacy Excel (.xls / .xlt) ─────────────────────────────────────────────

    fun extractXlsPreview(bytes: ByteArray): XlsPreview? {
        val ole = Ole2CompoundFile.parse(bytes) ?: return null
        val book = ole.readStream("Workbook") ?: ole.readStream("Book") ?: return null
        if (book.size < 8) return null

        val buf = ByteBuffer.wrap(book).order(ByteOrder.LITTLE_ENDIAN)
        val sst = ArrayList<String>()
        var sheetName = "Sheet1"
        var foundSheetName = false
        var bofCount = 0
        var inFirstSheet = false
        val grid = HashMap<Int, HashMap<Int, String>>()
        var maxRow = -1
        var maxCol = -1

        var pos = 0
        while (pos + 4 <= book.size) {
            val recId = buf.getShort(pos).toInt() and 0xFFFF
            val recLen = buf.getShort(pos + 2).toInt() and 0xFFFF
            pos += 4
            if (pos + recLen > book.size) break
            val recStart = pos
            val recEnd = pos + recLen

            when (recId) {
                0x0809 -> { // BOF
                    bofCount++
                    if (bofCount == 2) {
                        inFirstSheet = true
                    } else if (bofCount > 2) {
                        break // Stop after first worksheet
                    }
                }
                0x0085 -> { // BOUNDSHEET
                    if (!foundSheetName && recLen >= 8) {
                        val nameLen = book[recStart + 6].toInt() and 0xFF
                        val flags = book[recStart + 7].toInt() and 0xFF
                        val isUtf16 = (flags and 0x01) != 0
                        val nameBytes = if (isUtf16) nameLen * 2 else nameLen
                        if (recStart + 8 + nameBytes <= recEnd) {
                            sheetName = if (isUtf16) {
                                String(book, recStart + 8, nameBytes, Charsets.UTF_16LE)
                            } else {
                                String(book, recStart + 8, nameBytes, Charsets.ISO_8859_1)
                            }.trim().ifEmpty { "Sheet1" }
                            foundSheetName = true
                        }
                    }
                }
                0x00FC -> { // SST (Shared String Table)
                    pos = parseSst(book, buf, recStart, recEnd, sst)
                    continue
                }
                0x00FD -> { // LABELSST
                    if (inFirstSheet && recLen >= 10) {
                        val row = buf.getShort(recStart).toInt() and 0xFFFF
                        val col = buf.getShort(recStart + 2).toInt() and 0xFFFF
                        val sstIdx = buf.getInt(recStart + 6)
                        if (row < MAX_PREVIEW_ROWS && col < MAX_PREVIEW_COLS && sstIdx in sst.indices) {
                            grid.getOrPut(row) { HashMap() }[col] = sst[sstIdx]
                            if (row > maxRow) maxRow = row
                            if (col > maxCol) maxCol = col
                        }
                    }
                }
                0x0204 -> { // LABEL (BIFF5/8 inline string)
                    if (inFirstSheet && recLen >= 8) {
                        val row = buf.getShort(recStart).toInt() and 0xFFFF
                        val col = buf.getShort(recStart + 2).toInt() and 0xFFFF
                        val strLen = buf.getShort(recStart + 6).toInt() and 0xFFFF
                        if (row < MAX_PREVIEW_ROWS && col < MAX_PREVIEW_COLS && recStart + 8 < recEnd) {
                            val text = if (recStart + 8 + strLen == recEnd) {
                                String(book, recStart + 8, strLen, Charsets.ISO_8859_1)
                            } else {
                                val flags = book[recStart + 8].toInt() and 0xFF
                                val isUtf16 = (flags and 0x01) != 0
                                val byteLen = (if (isUtf16) strLen * 2 else strLen).coerceAtMost(recEnd - (recStart + 9))
                                if (byteLen > 0) {
                                    String(book, recStart + 9, byteLen, if (isUtf16) Charsets.UTF_16LE else Charsets.ISO_8859_1)
                                } else ""
                            }
                            if (text.isNotEmpty()) {
                                grid.getOrPut(row) { HashMap() }[col] = text
                                if (row > maxRow) maxRow = row
                                if (col > maxCol) maxCol = col
                            }
                        }
                    }
                }
                0x0203 -> { // NUMBER
                    if (inFirstSheet && recLen >= 14) {
                        val row = buf.getShort(recStart).toInt() and 0xFFFF
                        val col = buf.getShort(recStart + 2).toInt() and 0xFFFF
                        if (row < MAX_PREVIEW_ROWS && col < MAX_PREVIEW_COLS) {
                            val num = buf.getDouble(recStart + 6)
                            grid.getOrPut(row) { HashMap() }[col] = formatNumber(num)
                            if (row > maxRow) maxRow = row
                            if (col > maxCol) maxCol = col
                        }
                    }
                }
                0x027E -> { // RK
                    if (inFirstSheet && recLen >= 10) {
                        val row = buf.getShort(recStart).toInt() and 0xFFFF
                        val col = buf.getShort(recStart + 2).toInt() and 0xFFFF
                        if (row < MAX_PREVIEW_ROWS && col < MAX_PREVIEW_COLS) {
                            val rk = buf.getInt(recStart + 6)
                            grid.getOrPut(row) { HashMap() }[col] = formatNumber(decodeRk(rk))
                            if (row > maxRow) maxRow = row
                            if (col > maxCol) maxCol = col
                        }
                    }
                }
                0x00BD -> { // MULRK
                    if (inFirstSheet && recLen >= 10) {
                        val row = buf.getShort(recStart).toInt() and 0xFFFF
                        val firstCol = buf.getShort(recStart + 2).toInt() and 0xFFFF
                        val count = (recLen - 6) / 6
                        if (row < MAX_PREVIEW_ROWS) {
                            for (i in 0 until count) {
                                val col = firstCol + i
                                if (col >= MAX_PREVIEW_COLS) break
                                val rk = buf.getInt(recStart + 4 + i * 6 + 2)
                                grid.getOrPut(row) { HashMap() }[col] = formatNumber(decodeRk(rk))
                                if (row > maxRow) maxRow = row
                                if (col > maxCol) maxCol = col
                            }
                        }
                    }
                }
            }
            pos = recEnd
        }

        if (maxRow < 0 || maxCol < 0) return null
        val rows = ArrayList<List<String>>(maxRow + 1)
        for (r in 0..maxRow) {
            val rowMap = grid[r]
            val row = ArrayList<String>(maxCol + 1)
            for (c in 0..maxCol) {
                row.add(rowMap?.get(c).orEmpty())
            }
            rows.add(row)
        }
        return XlsPreview(sheetName = sheetName, rows = rows)
    }

    private fun parseSst(
        book: ByteArray,
        buf: ByteBuffer,
        recStart: Int,
        recEnd: Int,
        sst: MutableList<String>
    ): Int {
        if (recEnd - recStart < 8) return recEnd
        val uniqueCount = buf.getInt(recStart + 4).coerceIn(0, 20_000)
        var curPos = recStart + 8
        var curEnd = recEnd

        fun advanceToContinueIfNeeded(): Boolean {
            if (curPos < curEnd) return true
            if (curEnd + 4 > book.size) return false
            val nextId = buf.getShort(curEnd).toInt() and 0xFFFF
            if (nextId != 0x003C) return false // CONTINUE
            val nextLen = buf.getShort(curEnd + 2).toInt() and 0xFFFF
            curPos = curEnd + 4
            curEnd = (curPos + nextLen).coerceAtMost(book.size)
            return curPos < curEnd
        }

        for (idx in 0 until uniqueCount) {
            if (!advanceToContinueIfNeeded()) break
            if (curPos + 3 > curEnd) break
            val charCount = buf.getShort(curPos).toInt() and 0xFFFF
            val flags = book[curPos + 2].toInt() and 0xFF
            curPos += 3

            var isUtf16 = (flags and 0x01) != 0
            val hasPhonetic = (flags and 0x04) != 0
            val hasRichText = (flags and 0x08) != 0

            val richRuns = if (hasRichText && curPos + 2 <= curEnd) {
                (buf.getShort(curPos).toInt() and 0xFFFF).also { curPos += 2 }
            } else 0
            val phoneticLen = if (hasPhonetic && curPos + 4 <= curEnd) {
                buf.getInt(curPos).also { curPos += 4 }
            } else 0

            val sb = StringBuilder(charCount.coerceAtMost(256))
            var remaining = charCount
            while (remaining > 0) {
                if (curPos >= curEnd) {
                    if (!advanceToContinueIfNeeded()) break
                    // First byte of a CONTINUE record splitting a string is the new high-byte flag.
                    val contFlags = book[curPos++].toInt() and 0xFF
                    isUtf16 = (contFlags and 0x01) != 0
                }
                val bytesPerChar = if (isUtf16) 2 else 1
                val availChars = ((curEnd - curPos) / bytesPerChar).coerceAtMost(remaining)
                if (availChars <= 0) break
                val byteLen = availChars * bytesPerChar
                if (sb.length < 256) {
                    val chunk = String(book, curPos, byteLen, if (isUtf16) Charsets.UTF_16LE else Charsets.ISO_8859_1)
                    sb.append(chunk)
                }
                curPos += byteLen
                remaining -= availChars
            }
            sst.add(sb.toString())

            // Skip trailing rich-text runs (4 bytes each) + phonetic bytes, crossing CONTINUE if needed.
            var skip = richRuns * 4 + phoneticLen
            while (skip > 0) {
                if (curPos >= curEnd) {
                    if (!advanceToContinueIfNeeded()) break
                }
                val step = min(skip, curEnd - curPos)
                curPos += step
                skip -= step
            }
        }
        return curEnd
    }

    private fun decodeRk(rk: Int): Double {
        val isInt = (rk and 0x02) != 0
        val div100 = (rk and 0x01) != 0
        var value = if (isInt) {
            (rk shr 2).toDouble()
        } else {
            val bits = (rk and 0xFFFFFFFC.toInt()).toLong() shl 32
            java.lang.Double.longBitsToDouble(bits)
        }
        if (div100) value /= 100.0
        return value
    }

    private fun formatNumber(value: Double): String {
        if (!value.isFinite()) return ""
        val rounded = value.roundToLong()
        return if (kotlin.math.abs(value - rounded.toDouble()) < 1e-9) {
            rounded.toString()
        } else {
            "%.2f".format(value).trimEnd('0').trimEnd('.')
        }
    }

    // ── OpenDocument Spreadsheet (.ods / .ots) ─────────────────────────────────

    fun extractOdsPreview(bytes: ByteArray): XlsPreview? {
        val contentXml = extractZipEntry(bytes, "content.xml") ?: return null
        var sheetName = "Sheet1"
        val rows = ArrayList<List<String>>()
        var inFirstTable = false
        var finishedFirstTable = false
        var currentRow: ArrayList<String>? = null
        var currentCellRepeat = 1
        var inCellText = false
        val cellBuf = StringBuilder()

        val sax = SAXParserFactory.newInstance().apply { isNamespaceAware = false }.newSAXParser()
        runCatching {
            sax.parse(ByteArrayInputStream(contentXml), object : DefaultHandler() {
                override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                    if (finishedFirstTable) return
                    when (qName) {
                        "table:table" -> {
                            if (!inFirstTable) {
                                inFirstTable = true
                                sheetName = attrs.getValue("table:name")?.takeIf { it.isNotBlank() } ?: "Sheet1"
                            }
                        }
                        "table:table-row" -> {
                            if (inFirstTable && rows.size < MAX_PREVIEW_ROWS) {
                                currentRow = ArrayList()
                            }
                        }
                        "table:table-cell", "table:covered-table-cell" -> {
                            if (currentRow != null && currentRow!!.size < MAX_PREVIEW_COLS) {
                                currentCellRepeat = attrs.getValue("table:number-columns-repeated")?.toIntOrNull()?.coerceIn(1, MAX_PREVIEW_COLS) ?: 1
                                cellBuf.setLength(0)
                                inCellText = true
                            }
                        }
                    }
                }

                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (inCellText && cellBuf.length < 120) {
                        cellBuf.append(ch, start, length)
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String) {
                    if (finishedFirstTable) return
                    when (qName) {
                        "table:table-cell", "table:covered-table-cell" -> {
                            val row = currentRow
                            if (row != null && inCellText) {
                                val text = cellBuf.toString().trim()
                                // Avoid padding trailing empty repeated cells across the whole row.
                                val repeat = if (text.isEmpty()) min(currentCellRepeat, MAX_PREVIEW_COLS - row.size) else currentCellRepeat
                                repeat(repeat) {
                                    if (row.size < MAX_PREVIEW_COLS) row.add(text)
                                }
                            }
                            inCellText = false
                        }
                        "table:table-row" -> {
                            val row = currentRow
                            if (row != null) {
                                while (row.isNotEmpty() && row.last().isEmpty()) row.removeAt(row.lastIndex)
                                if (row.isNotEmpty()) rows.add(row)
                                currentRow = null
                            }
                        }
                        "table:table" -> {
                            if (inFirstTable) finishedFirstTable = true
                        }
                    }
                }
            })
        }

        if (rows.isEmpty()) return null
        return XlsPreview(sheetName = sheetName, rows = rows)
    }

    // ── OpenDocument Presentation (.odp / .otp) ────────────────────────────────

    fun extractOdpPreview(bytes: ByteArray): PptPreview? {
        var contentXml: ByteArray? = null
        var firstPic: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (name == "content.xml") {
                    contentXml = zip.readBytes()
                } else if (firstPic == null && name.startsWith("Pictures/", ignoreCase = true) &&
                    (name.endsWith(".png", true) || name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) || name.endsWith(".webp", true))
                ) {
                    firstPic = zip.readBytes()
                }
                zip.closeEntry()
            }
        }

        val xml = contentXml ?: return firstPic?.let { PptPreview(null, emptyList(), it) }
        val lines = ArrayList<String>()
        var inFirstPage = false
        var finishedFirstPage = false
        var inPara = false
        val paraBuf = StringBuilder()

        val sax = SAXParserFactory.newInstance().apply { isNamespaceAware = false }.newSAXParser()
        runCatching {
            sax.parse(ByteArrayInputStream(xml), object : DefaultHandler() {
                override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                    if (finishedFirstPage) return
                    when (qName) {
                        "draw:page" -> if (!inFirstPage) inFirstPage = true
                        "text:p", "text:h" -> if (inFirstPage) {
                            inPara = true
                            paraBuf.setLength(0)
                        }
                    }
                }

                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (inPara && paraBuf.length < 400) {
                        paraBuf.append(ch, start, length)
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String) {
                    if (finishedFirstPage) return
                    when (qName) {
                        "text:p", "text:h" -> if (inPara) {
                            val text = paraBuf.toString().trim()
                            if (text.isNotEmpty() && lines.size < 18) lines.add(text)
                            inPara = false
                        }
                        "draw:page" -> if (inFirstPage) finishedFirstPage = true
                    }
                }
            })
        }

        if (lines.isEmpty() && firstPic == null) return null
        return PptPreview(
            title = lines.firstOrNull(),
            lines = if (lines.size > 1) lines.drop(1) else emptyList(),
            embeddedImageBytes = firstPic
        )
    }

    private fun extractZipEntry(bytes: ByteArray, entryName: String): ByteArray? {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == entryName) return zip.readBytes()
                zip.closeEntry()
            }
        }
        return null
    }
}
