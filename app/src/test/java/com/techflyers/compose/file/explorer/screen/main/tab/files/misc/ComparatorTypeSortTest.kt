package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import org.junit.Assert.assertEquals
import org.junit.Test

class ComparatorTypeSortTest {

    private class FakeHolder(
        override val displayName: String,
        override val isFolder: Boolean,
        override val extension: String = if (isFolder) "" else displayName.substringAfterLast('.', "").lowercase()
    ) : ContentHolder() {
        override val uniquePath: String = "/test/$displayName"
        override val lastModified: Long = 0L
        override val size: Long = 0L
        override val canRead: Boolean = true
        override val canWrite: Boolean = true
        override val canAddNewContent: Boolean = isFolder
        override suspend fun getDetails(): String = ""
        override suspend fun listContent(): ArrayList<out ContentHolder> = arrayListOf()
        override suspend fun getParent(): ContentHolder? = null
        override suspend fun createSubFile(name: String, onCreated: (ContentHolder?) -> Unit) = onCreated(null)
        override suspend fun createSubFolder(name: String, onCreated: (ContentHolder?) -> Unit) = onCreated(null)
        override suspend fun getContentCount(): ContentCount = ContentCount()
        override suspend fun findFile(name: String): ContentHolder? = null
        override suspend fun isValid(): Boolean = true
    }

    @Test
    fun typeAscendingKeepsFoldersSortedAZAndFilesCaseInsensitive() {
        val items = listOf(
            FakeHolder("zebra.dir", isFolder = true),
            FakeHolder("Beta", isFolder = true),
            FakeHolder("alpha", isFolder = true),
            FakeHolder("b.TXT", isFolder = false, extension = "TXT"),
            FakeHolder("a.jpg", isFolder = false, extension = "jpg"),
            FakeHolder("a.txt", isFolder = false, extension = "txt")
        )

        val sorted = items.sortedWith(Comparator { f1, f2 ->
            if (f1.isFolder != f2.isFolder) if (f1.isFolder) -1 else 1 else sortType.compare(f1, f2)
        })

        assertEquals(
            listOf("alpha", "Beta", "zebra.dir", "a.jpg", "a.txt", "b.TXT"),
            sorted.map { it.displayName }
        )
    }

    @Test
    fun typeDescendingKeepsFoldersSortedAZAndReversesExtensions() {
        val items = listOf(
            FakeHolder("zebra.dir", isFolder = true),
            FakeHolder("Beta", isFolder = true),
            FakeHolder("alpha", isFolder = true),
            FakeHolder("b.txt", isFolder = false),
            FakeHolder("a.jpg", isFolder = false),
            FakeHolder("a.txt", isFolder = false)
        )

        val sorted = items.sortedWith(Comparator { f1, f2 ->
            if (f1.isFolder != f2.isFolder) if (f1.isFolder) -1 else 1 else sortTypeRev.compare(f1, f2)
        })

        assertEquals(
            listOf("alpha", "Beta", "zebra.dir", "a.txt", "b.txt", "a.jpg"),
            sorted.map { it.displayName }
        )
    }
}
