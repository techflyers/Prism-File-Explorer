package com.techflyers.compose.file.explorer.perf

import com.techflyers.compose.file.explorer.common.magika.MagikaFileTypeDetector
import com.techflyers.compose.file.explorer.screen.viewer.model3d.loader.ModelParsers
import com.techflyers.compose.file.explorer.utils.SpreadsheetParser
import com.techflyers.compose.file.explorer.utils.xlsx.XlsxReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PerfFixesUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun csvParserHandlesQuotesEmbeddedNewlinesAndChunkBoundaries() {
        val padding = "x".repeat(16 * 1024 - 5)
        val csv = buildString {
            append("Name,Note,Value\r\n")
            append("\"Alpha\",\"line1\nline2\",42\r\n")
            append("\"He said \"\"hi\"\"\",,\r")
            append("  ,\t  ,   \n") // blank row skipped
            append(padding)
            append("\r\n") // CRLF split right across 16 KiB buffer boundary
            append("\"Tail\",\"end\",99")
        }
        val sheets = SpreadsheetParser.parseCsv(csv.byteInputStream(Charsets.UTF_8))
        assertEquals(1, sheets.size)
        val rows = sheets[0].rows
        assertEquals(5, rows.size)
        assertEquals(listOf("Name", "Note", "Value"), rows[0])
        assertEquals(listOf("Alpha", "line1\nline2", "42"), rows[1])
        assertEquals(listOf("He said \"hi\"", "", ""), rows[2])
        assertEquals(listOf(padding), rows[3])
        assertEquals(listOf("Tail", "end", "99"), rows[4])
    }

    @Test
    fun csvParserHandlesEmptyAndTsvInputs() {
        assertTrue(SpreadsheetParser.parseCsv("".byteInputStream()).isEmpty())
        val tsv = "a\tb\tc\n1\t2\t3\n"
        val sheets = SpreadsheetParser.parseCsv(tsv.byteInputStream(), delimiter = '\t')
        assertEquals(1, sheets.size)
        assertEquals(listOf(listOf("a", "b", "c"), listOf("1", "2", "3")), sheets[0].rows)
    }

    @Test
    fun magikaSampleOffsetsHandleOver2GbFilesWithoutOverflow() {
        val threeGb = 3L * 1024L * 1024L * 1024L
        val (beg, mid, end) = MagikaFileTypeDetector.computeSampleOffsets(
            fileLength = threeGb,
            begSize = 1024,
            midSize = 512,
            endSize = 1024
        )
        assertEquals(1024, beg)
        assertEquals(threeGb / 2L - 256L, mid)
        assertEquals(threeGb - 1024L, end)

        val (beg0, mid0, end0) = MagikaFileTypeDetector.computeSampleOffsets(0L, 1024, 0, 1024)
        assertEquals(0, beg0)
        assertEquals(0L, mid0)
        assertEquals(0L, end0)

        val (begSmall, midSmall, endSmall) = MagikaFileTypeDetector.computeSampleOffsets(10L, 1024, 512, 1024)
        assertEquals(10, begSmall)
        assertEquals(0L, midSmall)
        assertEquals(0L, endSmall)
    }

    @Test
    fun modelParsersReadsGlbHeaderWithoutFullHeapCopy() {
        val json = """{"asset":{"version":"2.0"},"accessors":[{"count":24},{"count":36}],"meshes":[{"primitives":[{"attributes":{"POSITION":0,"COLOR_0":0},"indices":1}]}]}"""
        val jsonBytes = json.toByteArray(Charsets.UTF_8)
        val paddedLen = (jsonBytes.size + 3) and -4
        val glbBytes = ByteArray(12 + 8 + paddedLen)
        val bb = ByteBuffer.wrap(glbBytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0x46546C67)
        bb.putInt(2)
        bb.putInt(glbBytes.size)
        bb.putInt(paddedLen)
        bb.putInt(0x4E4F534A)
        bb.put(jsonBytes)
        while (bb.position() < glbBytes.size) bb.put(0x20.toByte())

        val glbFile = File(tempFolder.root, "sample.glb").apply { writeBytes(glbBytes) }
        val quick = ModelParsers.inspectQuickMetadata(glbFile)
        assertNotNull(quick)
        assertEquals(24, quick!!.vertexCount)
        assertEquals(12, quick.triangleCount)
        assertTrue(quick.hasVertexColors)

        val loaded = ModelParsers.loadModel(glbFile)
        assertTrue(loaded.buffer.isDirect)
        assertEquals(glbBytes.size, loaded.buffer.remaining())
        assertEquals(24, loaded.stats.vertexCount)

        val badFile = File(tempFolder.root, "bad.glb").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val badStats = ModelParsers.inspectQuickMetadata(badFile)
        assertNotNull(badStats)
        assertEquals(0, badStats!!.vertexCount)
    }

    @Test
    fun xlsxReaderStreamingCellParserHandlesNumbersStringsFormulasAndInlineRichText() {
        val prevFactory = XlsxReader.parserFactory
        val pullFactory = runCatching { XmlPullParserFactory.newInstance() }.getOrNull()
        if (pullFactory == null) return
        XlsxReader.parserFactory = { pullFactory.newPullParser() }
        try {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                fun put(name: String, xml: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(xml.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                put(
                    "xl/workbook.xml",
                    """<workbook><sheets><sheet name="Data" sheetId="1" r:id="rId1"/></sheets></workbook>"""
                )
                put(
                    "xl/_rels/workbook.xml.rels",
                    """<Relationships><Relationship Id="rId1" Target="worksheets/sheet1.xml"/></Relationships>"""
                )
                put(
                    "xl/sharedStrings.xml",
                    """<sst><si><t>Hello</t></si></sst>"""
                )
                put(
                    "xl/worksheets/sheet1.xml",
                    """
                    <worksheet><sheetData>
                      <row r="1">
                        <c r="A1" t="s"><v>0</v></c>
                        <c r="B1"><v>42.5</v></c>
                        <c r="C1" s="1"/>
                        <c r="D1"/>
                        <c r="E1"><f t="shared" si="0" ref="E1:E2">B1*2</f><v>85</v></c>
                        <c r="F1" t="inlineStr"><is><t>PlainInline</t></is></c>
                        <c r="G1" t="inlineStr"><is><r><rPr><b/></rPr><t>Rich</t></r><r><t>Text</t></r></is></c>
                      </row>
                    </sheetData></worksheet>
                    """.trimIndent()
                )
            }
            val wb = XlsxReader.read(out.toByteArray())
            val xlsxFile = File(tempFolder.root, "stream_test.xlsx").apply { writeBytes(out.toByteArray()) }
            val wbFile = XlsxReader.read(xlsxFile)
            assertTrue(wb.editable)
            assertTrue(wbFile.editable)
            assertEquals(1, wb.sheets.size)
            assertEquals(1, wbFile.sheets.size)
            val sf = wbFile.sheets[0]
            assertEquals("Data", sf.name)
            assertEquals("0", sf.cell(0, 0)?.raw)
            assertEquals("42.5", sf.cell(0, 1)?.raw)
            assertEquals("B1*2", sf.cell(0, 4)?.formula?.text)
            assertEquals("PlainInline", sf.cell(0, 5)?.raw)
            assertEquals("RichText", sf.cell(0, 6)?.raw)
            assertEquals(2, sf.cell(0, 6)?.rich?.runs?.size)
            val s = wb.sheets[0]
            assertEquals("Data", s.name)
            assertEquals("0", s.cell(0, 0)?.raw)
            assertEquals("s", s.cell(0, 0)?.type)
            assertEquals("42.5", s.cell(0, 1)?.raw)
            assertEquals(1, s.cell(0, 2)?.style)
            assertNull(s.cell(0, 3))
            assertEquals("B1*2", s.cell(0, 4)?.formula?.text)
            assertEquals("shared", s.cell(0, 4)?.formula?.type)
            assertEquals("85", s.cell(0, 4)?.raw)
            assertEquals("PlainInline", s.cell(0, 5)?.raw)
            assertEquals("RichText", s.cell(0, 6)?.raw)
            assertEquals(2, s.cell(0, 6)?.rich?.runs?.size)
        } finally {
            XlsxReader.parserFactory = prevFactory
        }
    }
}
