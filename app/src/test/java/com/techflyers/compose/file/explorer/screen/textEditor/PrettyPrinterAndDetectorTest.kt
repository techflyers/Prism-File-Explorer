package com.techflyers.compose.file.explorer.screen.textEditor

import com.techflyers.compose.file.explorer.screen.textEditor.detection.CodeLanguageDetector
import com.techflyers.compose.file.explorer.screen.textEditor.detection.DetectionSource
import com.techflyers.compose.file.explorer.screen.textEditor.filetype.BuiltinFileType
import com.techflyers.compose.file.explorer.screen.textEditor.filetype.FileTypeManager
import com.techflyers.compose.file.explorer.screen.textEditor.formatter.BraceCodePrettyPrinter
import com.techflyers.compose.file.explorer.screen.textEditor.formatter.FormatSyntaxException
import com.techflyers.compose.file.explorer.screen.textEditor.formatter.JsonPrettyPrinter
import com.techflyers.compose.file.explorer.screen.textEditor.formatter.MarkupPrettyPrinter
import com.techflyers.compose.file.explorer.screen.textEditor.formatter.SqlPrettyPrinter
import com.techflyers.compose.file.explorer.screen.textEditor.formatter.StylesheetPrettyPrinter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PrettyPrinterAndDetectorTest {

    @Test
    fun jsonPrettyPrinterPreservesOrderAndNumbers() {
        val raw = """{"z":1.00,"a":[true,null,{"nested":"v\"1"}],"empty":{}}"""
        val out = JsonPrettyPrinter.prettyPrint(raw, "  ")
        val zIdx = out.indexOf("\"z\"")
        val aIdx = out.indexOf("\"a\"")
        assertTrue(zIdx in 0 until aIdx)
        assertTrue(out.contains("1.00"))
        assertTrue(out.contains("\"nested\": \"v\\\"1\""))
        assertTrue(out.contains("\"empty\": {}"))
    }

    @Test
    fun jsonPrettyPrinterHandlesJsonLinesAndEmptyWhitespace() {
        assertEquals("   \n  ", JsonPrettyPrinter.prettyPrint("   \n  "))
        val jsonl = """{"id":1}
{"id":2}"""
        val out = JsonPrettyPrinter.prettyPrint(jsonl, "  ")
        assertTrue(out.contains("{\n  \"id\": 1\n}\n{\n  \"id\": 2\n}"))
    }

    @Test
    fun jsonPrettyPrinterReportsSyntaxErrors() {
        assertThrows(FormatSyntaxException::class.java) {
            JsonPrettyPrinter.prettyPrint("""{"broken": [1, 2}""")
        }
    }

    @Test
    fun markupPrettyPrinterFormatsXmlAndHtmlVoidTags() {
        val xml = """<?xml version="1.0"?><root><!--hi--><item id="1">val</item><empty/></root>"""
        val xmlOut = MarkupPrettyPrinter.prettyPrint(xml, "  ", isHtmlMode = false)
        assertEquals(
            """
            <?xml version="1.0"?>
            <root>
              <!--hi-->
              <item id="1">val</item>
              <empty/>
            </root>
            """.trimIndent(),
            xmlOut
        )

        val html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body><div>Hello<br>World</div></body></html>"
        val htmlOut = MarkupPrettyPrinter.prettyPrint(html, "  ", isHtmlMode = true)
        assertTrue(htmlOut.contains("<meta charset=\"utf-8\">\n  </head>"))
        assertTrue(htmlOut.contains("<br>\n"))
    }

    @Test
    fun stylesheetPrettyPrinterFormatsMinifiedCssAndScss() {
        val css = "body{color:#fff;margin:0} .card:hover{background:url(\"a;b.png\");border:1px solid red}"
        val out = StylesheetPrettyPrinter.prettyPrint(css, "  ")
        assertTrue(out.contains("body {\n  color: #fff;\n  margin: 0\n}"))
        assertTrue(out.contains(".card:hover {\n  background: url(\"a;b.png\");\n  border: 1px solid red\n}"))
    }

    @Test
    fun braceCodePrettyPrinterHandlesLoopsStringsAndChainedElse() {
        val src = """function test(n){const s="a;b{c}";for(let i=0;i<n;i++){if(i>0){return s;}else{continue;}}}"""
        val out = BraceCodePrettyPrinter.prettyPrint(src, "  ")
        assertTrue(out.contains("function test(n) {"))
        assertTrue(out.contains("const s=\"a;b{c}\";"))
        assertTrue(out.contains("for(let i=0;i<n;i++) {"))
        assertTrue(out.contains("} else {"))
    }

    @Test
    fun sqlPrettyPrinterFormatsClausesAndPreservesLiterals() {
        val sql = "select u.id,u.name from users u left join orders o on u.id=o.user_id where o.status='SELECT FROM' and u.active=1 order by u.id"
        val out = SqlPrettyPrinter.prettyPrint(sql, "  ")
        assertTrue(out.contains("SELECT"))
        assertTrue(out.contains("\nFROM users u"))
        assertTrue(out.contains("\nLEFT JOIN orders o"))
        assertTrue(out.contains("'SELECT FROM'"))
        assertTrue(out.contains("\nORDER BY u.id"))
    }

    @Test
    fun fileTypeAndDetectorIdentifyExtensionlessAndCodeContent() {
        assertEquals(BuiltinFileType.SHELL, FileTypeManager.fromFileName("Dockerfile"))
        assertEquals(BuiltinFileType.SHELL, FileTypeManager.fromFileName("Makefile"))
        assertEquals(BuiltinFileType.PROPERTIES, FileTypeManager.fromFileName(".env"))
        assertEquals(BuiltinFileType.KOTLIN, FileTypeManager.fromFileName("build.gradle.kts"))

        val py = CodeLanguageDetector.detect(
            fileName = "script",
            content = "#!/usr/bin/env python3\nprint('hi')\n",
            useMagika = false
        )
        assertEquals(BuiltinFileType.PYTHON, py.fileType)
        assertEquals(DetectionSource.SHEBANG, py.source)

        val kt = CodeLanguageDetector.detect(
            fileName = "notes.txt",
            content = "data class User(val id: Int)\nfun greet(u: User) { println(u.id) }\n",
            useMagika = false
        )
        assertEquals(BuiltinFileType.KOTLIN, kt.fileType)
        assertEquals(DetectionSource.HEURISTIC, kt.source)

        val jsonRes = CodeLanguageDetector.detect(
            fileName = "payload",
            content = """{"hello": "world", "count": 42}""",
            useMagika = false
        )
        assertEquals(BuiltinFileType.JSON, jsonRes.fileType)

        val rs = CodeLanguageDetector.detect(
            fileName = "snippet.txt",
            content = "pub struct Point { x: f32 }\nfn main() { let mut p = Point { x: 1.0 }; println!(\"{}\", p.x); }",
            useMagika = false
        )
        assertEquals(BuiltinFileType.RUST, rs.fileType)
    }
}
