package com.techflyers.compose.file.explorer.screen.preferences.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangelogMarkdownTest {

    @Test
    fun detectsRenderableMarkdown() {
        assertFalse(hasRenderableMarkdown(""))
        assertFalse(hasRenderableMarkdown("   \n\t  "))
        assertTrue(hasRenderableMarkdown("## v2.8\n- Added **Markdown** changelog with `code` and [link](https://example.com)"))
    }
}
