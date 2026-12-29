package com.techflyers.compose.file.explorer.plugin

import org.junit.Assert.assertEquals
import org.junit.Test

class LatexPluginClientTest {

    @Test
    fun formatCompileOutput_preservesErrorWhenLogIsPresent() {
        val out = LatexPluginClient.formatCompileOutput(
            ok = false,
            log = "note: downloading hyph-lv.tex\n",
            err = "LaTeX compilation timed out after 360s"
        )
        assertEquals(
            "LaTeX compilation timed out after 360s\n\nnote: downloading hyph-lv.tex\n",
            out
        )
    }

    @Test
    fun formatCompileOutput_doesNotDuplicateErrorAlreadyInLog() {
        val out = LatexPluginClient.formatCompileOutput(
            ok = false,
            log = "error: Compilation failed (exit code 1)",
            err = "Compilation failed (exit code 1)"
        )
        assertEquals("error: Compilation failed (exit code 1)", out)
    }

    @Test
    fun formatCompileOutput_fallsBackBetweenLogAndErr() {
        assertEquals(
            "LaTeX compilation cancelled",
            LatexPluginClient.formatCompileOutput(ok = false, log = "", err = "LaTeX compilation cancelled")
        )
        assertEquals(
            "Writing document.pdf",
            LatexPluginClient.formatCompileOutput(ok = true, log = "Writing document.pdf", err = "ignored")
        )
        assertEquals(
            "warning only",
            LatexPluginClient.formatCompileOutput(ok = true, log = "  ", err = "warning only")
        )
    }
}
