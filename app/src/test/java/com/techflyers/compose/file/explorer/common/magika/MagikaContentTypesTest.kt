package com.techflyers.compose.file.explorer.common.magika

import com.techflyers.compose.file.explorer.common.appJson
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MagikaContentTypesTest {
    private val assets = File("src/main/assets/magika")
    private val kb = parseMagikaContentTypes(File(assets, "content_types_kb.min.json").readText())

    @Test
    fun everyModelLabelIsInTheKb() {
        val config = appJson.parseToJsonElement(File(assets, "config.json").readText()).jsonObject
        val labels = config.getValue("target_labels_space").jsonArray.map { it.jsonPrimitive.content } +
            config["overwrite_map"]?.jsonObject?.values?.map { it.jsonPrimitive.content }.orEmpty()
        assertEquals(emptyList<String>(), labels.filter { it !in kb })
    }

    @Test
    fun fortranIsTextAndLatexIsTex() {
        val fortran = kb.getValue("fortran")
        assertTrue(fortran.isText)
        assertTrue("f90" in fortran.extensions)
        assertEquals("code", fortran.group)
        assertEquals("text/x-tex", kb.getValue("latex").mimeType)
    }

    @Test
    fun missingMimeFallsBackOnIsText() {
        val parsed = parseMagikaContentTypes("""{"a":{"mime_type":null,"is_text":true,"extensions":[]}}""")
        assertEquals("text/plain", parsed.getValue("a").mimeType)
    }
}
