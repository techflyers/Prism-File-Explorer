package com.techflyers.compose.file.explorer.screen.main.tab.files

import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileListCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ResolvePasteDestinationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class StubHolder(
        override val isFolder: Boolean,
        override val canAddNewContent: Boolean,
        override val canWrite: Boolean,
        override val uniquePath: String = "/stub"
    ) : ContentHolder() {
        override val displayName: String = "stub"
        override val lastModified: Long = 0L
        override val size: Long = 0L
        override val extension: String = ""
        override val canRead: Boolean = true
        override suspend fun isValid(): Boolean = true
        override suspend fun getParent(): ContentHolder? = null
        override suspend fun listContent(): ArrayList<out ContentHolder> = arrayListOf()
        override suspend fun getContentCount() = com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ContentCount(0, 0)
        override suspend fun findFile(name: String): ContentHolder? = null
    }

    @Test
    fun concreteWritableFolder_returnsSameFolder() {
        val folder = StubHolder(isFolder = true, canAddNewContent = true, canWrite = true)
        assertSame(folder, FilesTab.resolvePasteDestination(folder))
    }

    @Test
    fun concreteReadOnlyOrNonAddableFolder_returnsNull() {
        assertNull(FilesTab.resolvePasteDestination(StubHolder(isFolder = true, canAddNewContent = true, canWrite = false)))
        assertNull(FilesTab.resolvePasteDestination(StubHolder(isFolder = true, canAddNewContent = false, canWrite = true)))
        assertNull(FilesTab.resolvePasteDestination(StubHolder(isFolder = false, canAddNewContent = true, canWrite = true)))
    }

    @Test
    fun virtualFolder_withoutWritableDirectoryCategory_returnsNull() {
        val virtual = StubHolder(isFolder = true, canAddNewContent = true, canWrite = true, uniquePath = "virtual://video")
        val factory = { f: java.io.File -> StubHolder(true, true, true, uniquePath = f.absolutePath) }

        assertNull(FilesTab.resolvePasteDestinationInternal(virtual, isVirtual = true, selectedCategory = null, localHolderFactory = factory))
        assertNull(FilesTab.resolvePasteDestinationInternal(virtual, isVirtual = true, selectedCategory = FileListCategory("All", "all"), localHolderFactory = factory))

        val regularFile = tempFolder.newFile("clip.mp4")
        assertNull(FilesTab.resolvePasteDestinationInternal(virtual, isVirtual = true, selectedCategory = FileListCategory("File", regularFile), localHolderFactory = factory))

        val missingDir = tempFolder.root.resolve("does_not_exist")
        assertNull(FilesTab.resolvePasteDestinationInternal(virtual, isVirtual = true, selectedCategory = FileListCategory("Missing", missingDir), localHolderFactory = factory))

        val readOnlyDir = tempFolder.newFolder("readonly_movies")
        if (readOnlyDir.setWritable(false)) {
            try {
                if (!readOnlyDir.canWrite()) {
                    assertNull(
                        FilesTab.resolvePasteDestinationInternal(
                            virtual,
                            isVirtual = true,
                            selectedCategory = FileListCategory("ReadOnly", readOnlyDir),
                            localHolderFactory = factory
                        )
                    )
                }
            } finally {
                readOnlyDir.setWritable(true)
            }
        }
    }

    @Test
    fun virtualFolder_withWritableDirectoryCategory_returnsResolvedLocalFolder() {
        val virtual = StubHolder(isFolder = true, canAddNewContent = true, canWrite = true, uniquePath = "virtual://video")
        val dir = tempFolder.newFolder("movies")
        val resolved = FilesTab.resolvePasteDestinationInternal(
            folder = virtual,
            isVirtual = true,
            selectedCategory = FileListCategory("Movies", dir),
            localHolderFactory = { f -> StubHolder(isFolder = true, canAddNewContent = true, canWrite = true, uniquePath = f.absolutePath) }
        )
        assertEquals(dir.absolutePath, resolved?.uniquePath)
    }
}
