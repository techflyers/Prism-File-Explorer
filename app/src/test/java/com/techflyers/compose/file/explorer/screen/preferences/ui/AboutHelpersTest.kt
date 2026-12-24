package com.techflyers.compose.file.explorer.screen.preferences.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutHelpersTest {

    @Test
    fun isPrismPluginPackage_detectsCurrentAndLegacyPrefixes() {
        assertTrue(isPrismPluginPackage("com.techflyers.prism.plugin.latex"))
        assertTrue(isPrismPluginPackage("com.techflyers.prism.plugin.vlc"))
        assertTrue(isPrismPluginPackage("com.techflyers.compose.file.explorer.plugin.office"))
        assertFalse(isPrismPluginPackage("com.techflyers.prism"))
        assertFalse(isPrismPluginPackage("com.example.prism.plugin.latex"))
    }

    @Test
    fun formatBugReportPayload_joinsDiagnosticsAndLogsCleanly() {
        val payload = formatBugReportPayload("App: Prism\n", "\n=== Errors (1) ===\nBoom\n")
        assertEquals("App: Prism\n\n=== Errors (1) ===\nBoom", payload)
    }

    @Test
    fun parseReleaseBodyLines_cleansMarkdownBulletsAndHeaders() {
        val raw = """
            ### What's Changed
            - Fixed brightness on rotate
            * Unified zoom steps
            • Added decimal size toggle
            
            Plain summary line
        """.trimIndent()
        assertEquals(
            listOf(
                "Fixed brightness on rotate",
                "Unified zoom steps",
                "Added decimal size toggle",
                "Plain summary line"
            ),
            parseReleaseBodyLines(raw)
        )
    }
}
