package com.techflyers.compose.file.explorer.screen.viewer.markdown

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownMathTest {
    @Test
    fun inlineAndDisplayMathKeepTheirTex() {
        val html = markdownToHtml("Energy \$E = mc^2\$ and $$\\int_0^1 x_1 \\, dx$$")
        assertTrue(html, html.contains("<span class=\"math-inline\">E = mc^2</span>"))
        // "_" and "\," must survive markdown parsing untouched.
        assertTrue(html, html.contains("<span class=\"math-display\">\\int_0^1 x_1 \\, dx</span>"))
    }

    @Test
    fun currencyIsNotMath() {
        val html = markdownToHtml("It costs $5 and $10.")
        assertFalse(html, html.contains("math-inline"))
    }

    @Test
    fun dollarsInCodeStayLiteral() {
        val html = markdownToHtml("Use `\$HOME` here.\n\n```bash\necho \$PATH \$USER\n```")
        assertFalse(html, html.contains("math-"))
        assertTrue(html, html.contains("echo \$PATH \$USER"))
    }

    @Test
    fun mathInImageAltBecomesPlainText() {
        val html = markdownToHtml("![area \$x^2\$](a.png)")
        assertTrue(html, html.contains("alt=\"area x^2\""))
    }

    @Test
    fun texIsHtmlEscaped() {
        val html = markdownToHtml("\$a<b\$")
        assertTrue(html, html.contains("a&lt;b"))
        assertFalse(html, html.contains("a<b"))
    }
}
