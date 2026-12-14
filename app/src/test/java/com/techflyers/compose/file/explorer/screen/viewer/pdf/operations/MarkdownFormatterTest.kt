package com.techflyers.compose.file.explorer.screen.viewer.pdf.operations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownFormatterTest {

    /** Lines laid out top to bottom at 14 pt spacing; [gapBefore] adds extra space above a line. */
    private class Page {
        val lines = mutableListOf<PdfTextLine>()
        private var y = 50f
        fun line(text: String, size: Float = 10f, bold: Boolean = false, left: Float = 72f, gapBefore: Float = 0f, mono: Boolean = false) {
            y += gapBefore
            lines += PdfTextLine(text, size, bold, top = y, bottom = y + size, left = left, mono = mono)
            y += size + 4f
        }
    }

    private fun page(block: Page.() -> Unit) = Page().apply(block).lines

    @Test
    fun headingsListsAndParagraphs() {
        val md = MarkdownFormatter.format(listOf(page {
            line("Olympic Running", size = 20f)
            line("Introduction", size = 14f, gapBefore = 10f)
            line("The fastest times for women's and men's", gapBefore = 10f)
            line("track races, from 100m to 10000m.")
            line("• first point", gapBefore = 10f)
            line("• second point")
            line("1. numbered item", gapBefore = 10f)
        }))
        assertEquals(
            """
            # Olympic Running

            ## Introduction

            The fastest times for women's and men's track races, from 100m to 10000m.

            - first point
            - second point
            1. numbered item

            """.trimIndent(),
            md
        )
    }

    @Test
    fun hyphenatedWordsAreRejoined() {
        val md = MarkdownFormatter.format(listOf(page {
            line("an impor-")
            line("tant result")
        }))
        assertEquals("an important result\n", md)
    }

    @Test
    fun paragraphContinuesAcrossAPageBreak() {
        val md = MarkdownFormatter.format(listOf(
            page { line("this sentence runs over") },
            page { line("the page break.") }
        ))
        assertEquals("this sentence runs over the page break.\n", md)
    }

    @Test
    fun pageNumbersAndRunningHeadersAreDropped() {
        val pages = (1..4).map { n ->
            page {
                line("Chapter 2 · Time series")
                line("Body text on page $n.", gapBefore = 10f)
                line("Page $n of 4", gapBefore = 10f)
            }
        }
        val md = MarkdownFormatter.format(pages)
        assertFalse(md.contains("Chapter 2"))
        assertFalse(md.contains("of 4"))
        assertTrue(md.contains("Body text on page 3."))
    }

    @Test
    fun boldBodyLineAndMarkdownLookalikesAreHandled() {
        val md = MarkdownFormatter.format(listOf(page {
            line("Definition", bold = true)
            line("# not a heading", gapBefore = 10f)
            line("1999. A year, not a list", gapBefore = 10f)
        }))
        assertTrue(md, md.contains("**Definition**"))
        assertTrue(md, md.contains("\\# not a heading"))
        assertTrue(md, md.contains("1999\\. A year, not a list"))
    }

    @Test
    fun linesWithTinyGlyphHeightsStillJoinAndCodeIsFenced() {
        // The PDF engine can report near-zero glyph heights, so top == bottom; only baselines tell lines apart.
        fun l(text: String, y: Float, mono: Boolean = false) = PdfTextLine(text, 10f, top = y, bottom = y, mono = mono)
        val md = MarkdownFormatter.format(listOf(listOf(
            l("A time series with \u00A0tsibble\u00A0 objects", 100f),
            l("and more text.", 112f),
            l("y <- tsibble(", 136f, mono = true),
            l("  Year = 2015:2019", 148f, mono = true),
            l("After the code.", 172f)
        )))
        assertEquals(
            "A time series with tsibble objects and more text.\n\n```\ny <- tsibble(\n  Year = 2015:2019\n```\n\nAfter the code.\n",
            md
        )
    }

    @Test
    fun columnRowsBecomeATableAndALoneGapIsText() {
        val md = MarkdownFormatter.format(listOf(page {
            line("Contents\t3")
            line("Intro.", gapBefore = 10f)
            line("Year\tObservation", gapBefore = 10f)
            line("2015\t123")
            line("2016\t39|x")
            line("After the table.", gapBefore = 10f)
        }))
        assertEquals(
            "Contents 3\n\nIntro.\n\n| Year | Observation |\n| --- | --- |\n| 2015 | 123 |\n| 2016 | 39\\|x |\n\nAfter the table.\n",
            md
        )
    }

    @Test
    fun shortRowsLineUpUnderTheNearestColumns() {
        val anchors = listOf(50f, 150f, 250f, 350f)
        // A value under the third column only, and a row missing its middle cells.
        assertEquals(listOf("Days", "", "365.25", ""), MarkdownFormatter.placeCells(listOf("Days", "365.25"), listOf(52f, 255f), anchors, 4))
        assertEquals(listOf("a", "", "", "d"), MarkdownFormatter.placeCells(listOf("a", "d"), listOf(50f, 340f), anchors, 4))
        // Two cells nearest the same column keep their order: the second moves right.
        assertEquals(listOf("", "x", "y", ""), MarkdownFormatter.placeCells(listOf("x", "y"), listOf(140f, 160f), anchors, 4))
        // No positions: pad at the end, as before.
        assertEquals(listOf("p", "q", "", ""), MarkdownFormatter.placeCells(listOf("p", "q"), emptyList(), anchors, 4))
    }

    @Test
    fun ocrBlocksBecomeParagraphs() {
        val md = MarkdownFormatter.format(listOf(listOf(PdfTextLine("First block."), PdfTextLine("Second block."))))
        assertEquals("First block.\n\nSecond block.\n", md)
    }
}
