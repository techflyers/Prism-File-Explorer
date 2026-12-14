package com.techflyers.compose.file.explorer.screen.main.tab.files.search

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ContentSearchTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun cacheExtractsOnceAndRereadsAnEditedFile() = runBlocking {
        val cache = ContentTextCache(tmp.newFolder("cache"), maxBytes = 1_000_000)
        val doc = tmp.newFile("a.pdf").apply { writeText("v1") }
        var calls = 0
        repeat(2) { assertEquals("text", cache.getOrPut(doc) { calls++; "text" }) }
        assertEquals(1, calls)

        doc.writeText("v2, longer")
        assertEquals("new", cache.getOrPut(doc) { calls++; "new" })
        assertEquals(2, calls)
    }

    @Test
    fun partialEntriesAreKeptButNotUsedAsWholeText() = runBlocking {
        val cache = ContentTextCache(tmp.newFolder("cache"), maxBytes = 1_000_000)
        val doc = tmp.newFile("b.pdf").apply { writeText("x") }
        assertNull(cache.read(doc))
        cache.write(doc, "page 1\u000Cpage 2", complete = false)
        val entry = cache.read(doc)!!
        assertFalse(entry.complete)
        assertEquals("page 1\u000Cpage 2", entry.text)
        assertEquals("whole", cache.getOrPut(doc) { "whole" })
        assertTrue(cache.read(doc)!!.complete)
    }

    @Test
    fun cacheDropsLeastRecentlyUsedPastTheLimit() = runBlocking {
        val dir = tmp.newFolder("cache")
        val cache = ContentTextCache(dir, maxBytes = 1_500)
        val random = java.util.Random(1)
        // Random letters compress to ~5 bits each, so each entry is ~620 bytes on disk.
        val docs = (1..4).map { i -> tmp.newFile("$i.pdf").apply { writeText("$i") } }
        docs.forEach { doc ->
            cache.getOrPut(doc) { (1..1000).map { 'a' + random.nextInt(26) }.joinToString("") }
            dir.listFiles()!!.forEach { it.setLastModified(it.lastModified() - 10_000) } // older than the next write
        }
        assertTrue(dir.listFiles()!!.sumOf { it.length() } <= 1_500)
        assertTrue(cache.read(docs.last()) != null)
        assertNull(cache.read(docs.first()))
    }

    @Test
    fun matchesAreLabelledByPageOrLine() {
        val (pages, pageCount) = findContentMatches("intro\u000Cthe olympics\nolympics again\u000Cend", byPage = true) {
            it.contains("olympics", ignoreCase = true)
        }
        assertEquals(2, pageCount)
        assertEquals(listOf(2, 2), pages.map { it.location })
        assertTrue(pages.all { it.isPage })

        val (lines, _) = findContentMatches("a\nb\na", byPage = false) { it == "a" }
        assertEquals(listOf(1, 3), lines.map { it.location })

        val (onPage7, _) = findContentMatches("x", byPage = true, firstPage = 7) { true }
        assertEquals(7, onPage7.single().location)
    }

    @Test
    fun storedMatchesAreCappedButCounted() {
        val text = List(MAX_CONTENT_MATCHES + 10) { "hit" }.joinToString("\n")
        val (found, count) = findContentMatches(text, byPage = false) { true }
        assertEquals(MAX_CONTENT_MATCHES, found.size)
        assertEquals(MAX_CONTENT_MATCHES + 10, count)
    }
}
