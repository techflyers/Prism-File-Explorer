package com.techflyers.compose.file.explorer.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LegacyOfficeParserTest {

    /**
     * Builds a minimal valid OLE2 / Compound File Binary (512-byte sectors) containing one or
     * more streams stored in regular FAT sectors (>= 4096 bytes each, padded if needed).
     */
    private fun buildOle2(streams: Map<String, ByteArray>): ByteArray {
        val sectorSize = 512
        val header = ByteArray(sectorSize)
        val hBuf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val magic = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
        )
        System.arraycopy(magic, 0, header, 0, 8)
        hBuf.putShort(24, 0x003E) // minor version
        hBuf.putShort(26, 0x0003) // major version 3
        hBuf.putShort(28, 0xFFFE.toShort()) // little-endian BOM
        hBuf.putShort(30, 9) // sector shift (512B)
        hBuf.putShort(32, 6) // mini sector shift (64B)
        hBuf.putInt(44, 1) // 1 FAT sector
        hBuf.putInt(48, 1) // first dir sector = 1
        hBuf.putInt(56, 4096) // mini stream cutoff
        hBuf.putInt(60, -2) // no mini-FAT
        hBuf.putInt(64, 0)
        hBuf.putInt(68, -2) // no DIFAT chain
        hBuf.putInt(72, 0)
        for (i in 0 until 109) hBuf.putInt(76 + i * 4, -1)
        hBuf.putInt(76, 0) // FAT is at sector 0

        // Sector 0 = FAT, Sector 1 = Directory, Sector 2+ = stream data
        val fat = IntArray(sectorSize / 4) { -1 }
        fat[0] = -3 // FATSECT
        fat[1] = -2 // ENDOFCHAIN (1-sector directory)

        val dir = ByteArray(sectorSize)
        val dBuf = ByteBuffer.wrap(dir).order(ByteOrder.LITTLE_ENDIAN)
        // Entry 0: Root Entry
        writeDirEntry(dir, dBuf, 0, "Root Entry", type = 5, startSector = -2, size = 0)

        val dataSectors = ArrayList<ByteArray>()
        var nextSector = 2
        var dirIdx = 1
        for ((name, raw) in streams) {
            // Ensure >= 4096 bytes so it uses regular FAT sectors in this helper
            val paddedSize = maxOf(raw.size, 4096)
            val sectorCount = (paddedSize + sectorSize - 1) / sectorSize
            val startSec = nextSector
            for (s in 0 until sectorCount) {
                val secBytes = ByteArray(sectorSize)
                val copyStart = s * sectorSize
                if (copyStart < raw.size) {
                    val copyLen = minOf(sectorSize, raw.size - copyStart)
                    System.arraycopy(raw, copyStart, secBytes, 0, copyLen)
                }
                dataSectors.add(secBytes)
                fat[nextSector] = if (s == sectorCount - 1) -2 else (nextSector + 1)
                nextSector++
            }
            writeDirEntry(dir, dBuf, dirIdx++, name, type = 2, startSector = startSec, size = paddedSize)
        }

        val fatBytes = ByteArray(sectorSize)
        val fBuf = ByteBuffer.wrap(fatBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in fat.indices) fBuf.putInt(i * 4, fat[i])

        val out = ByteArrayOutputStream()
        out.write(header)
        out.write(fatBytes)
        out.write(dir)
        for (s in dataSectors) out.write(s)
        return out.toByteArray()
    }

    private fun writeDirEntry(
        dir: ByteArray,
        buf: ByteBuffer,
        index: Int,
        name: String,
        type: Int,
        startSector: Int,
        size: Int
    ) {
        val base = index * 128
        val utf16 = (name + "\u0000").toByteArray(Charsets.UTF_16LE)
        System.arraycopy(utf16, 0, dir, base, minOf(utf16.size, 64))
        buf.putShort(base + 64, minOf(utf16.size, 64).toShort())
        dir[base + 66] = type.toByte()
        buf.putInt(base + 116, startSector)
        buf.putInt(base + 120, size)
    }

    @Test
    fun parsesOle2AndExtractsPptTextAtoms() {
        val slideTitle = "Quarterly Review"
        val bullet = "Revenue grew 24% YoY"
        val titleBytes = slideTitle.toByteArray(Charsets.UTF_16LE)
        val bulletBytes = bullet.toByteArray(Charsets.ISO_8859_1)

        val stream = ByteArrayOutputStream()
        // TextCharsAtom (0x0FA0)
        stream.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(0x0000).putShort(0x0FA0).putInt(titleBytes.size).array())
        stream.write(titleBytes)
        // TextBytesAtom (0x0FA8)
        stream.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(0x0000).putShort(0x0FA8).putInt(bulletBytes.size).array())
        stream.write(bulletBytes)

        val pptOle2 = buildOle2(mapOf("PowerPoint Document" to stream.toByteArray()))
        val preview = LegacyOfficeParser.extractPptPreview(pptOle2)
        assertNotNull(preview)
        assertEquals("Quarterly Review", preview!!.title)
        assertTrue(preview.lines.contains("Revenue grew 24% YoY"))
    }

    @Test
    fun parsesOle2AndExtractsXlsCells() {
        val book = ByteArrayOutputStream()
        fun writeRec(id: Int, payload: ByteArray) {
            book.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(id.toShort()).putShort(payload.size.toShort()).array())
            book.write(payload)
        }
        // Workbook Globals BOF
        writeRec(0x0809, ByteArray(16))
        // BOUNDSHEET "Sales"
        val nameBytes = "Sales".toByteArray(Charsets.ISO_8859_1)
        val bs = ByteBuffer.allocate(8 + nameBytes.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0).putShort(0).put(nameBytes.size.toByte()).put(0.toByte()).put(nameBytes).array()
        writeRec(0x0085, bs)
        // SST with 1 string: "Item"
        val sstStr = "Item".toByteArray(Charsets.ISO_8859_1)
        val sst = ByteBuffer.allocate(8 + 3 + sstStr.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(1).putInt(1)
            .putShort(sstStr.size.toShort()).put(0.toByte()).put(sstStr).array()
        writeRec(0x00FC, sst)
        // Worksheet BOF
        writeRec(0x0809, ByteArray(16))
        // LABELSST at (0, 0) -> sst[0] = "Item"
        val labelSst = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(0).putShort(0).putShort(0).putInt(0).array()
        writeRec(0x00FD, labelSst)
        // NUMBER at (0, 1) -> 42.5
        val numRec = ByteBuffer.allocate(14).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(0).putShort(1).putShort(0).putDouble(42.5).array()
        writeRec(0x0203, numRec)

        val xlsOle2 = buildOle2(mapOf("Workbook" to book.toByteArray()))
        val preview = LegacyOfficeParser.extractXlsPreview(xlsOle2)
        assertNotNull(preview)
        assertEquals("Sales", preview!!.sheetName)
        assertEquals(1, preview.rows.size)
        assertEquals(listOf("Item", "42.5"), preview.rows[0])
    }

    @Test
    fun parsesOdsAndOdpZipPackages() {
        val odsZip = buildZip(
            "content.xml" to """
                <office:document-content>
                  <office:body><office:spreadsheet>
                    <table:table table:name="Budget">
                      <table:table-row>
                        <table:table-cell><text:p>Category</text:p></table:table-cell>
                        <table:table-cell><text:p>Amount</text:p></table:table-cell>
                      </table:table-row>
                      <table:table-row>
                        <table:table-cell><text:p>Cloud</text:p></table:table-cell>
                        <table:table-cell><text:p>1200</text:p></table:table-cell>
                      </table:table-row>
                    </table:table>
                  </office:spreadsheet></office:body>
                </office:document-content>
            """.trimIndent()
        )
        val ods = LegacyOfficeParser.extractOdsPreview(odsZip)
        assertNotNull(ods)
        assertEquals("Budget", ods!!.sheetName)
        assertEquals(listOf("Category", "Amount"), ods.rows[0])
        assertEquals(listOf("Cloud", "1200"), ods.rows[1])

        val odpZip = buildZip(
            "content.xml" to """
                <office:document-content>
                  <office:body><office:presentation>
                    <draw:page draw:name="page1">
                      <draw:frame><draw:text-box>
                        <text:p>Roadmap 2026</text:p>
                        <text:p>Ship remote thumbnails</text:p>
                      </draw:text-box></draw:frame>
                    </draw:page>
                  </office:presentation></office:body>
                </office:document-content>
            """.trimIndent()
        )
        val odp = LegacyOfficeParser.extractOdpPreview(odpZip)
        assertNotNull(odp)
        assertEquals("Roadmap 2026", odp!!.title)
        assertEquals(listOf("Ship remote thumbnails"), odp.lines)
    }

    private fun buildZip(vararg entries: Pair<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, text) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
