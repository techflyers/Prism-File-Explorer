package com.techflyers.compose.file.explorer.coil.remote

import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.RemoteFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.NetworkConnectionModel
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.RemoteFileItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class RemoteFileFetcherSupportTest {

    private fun connection(type: String, showThumbnails: Boolean = true) = NetworkConnectionModel(
        id = "conn-$type",
        name = "Test $type",
        type = type,
        host = "192.168.1.10",
        port = 22,
        username = "user",
        password = "secret",
        showThumbnails = showThumbnails
    )

    private fun holder(
        name: String,
        size: Long,
        type: String = "SFTP",
        showThumbnails: Boolean = true,
        isDir: Boolean = false
    ) = RemoteFileHolder(
        connection = connection(type, showThumbnails),
        remotePath = "/files/$name",
        item = RemoteFileItem(name = name, path = "/files/$name", isDirectory = isDir, size = size, modified = Date(1_700_000_000_000L))
    )

    @Test
    fun supportsImagesVideosAndPdfsAcrossAllProtocols() {
        val protocols = listOf("FTP", "SFTP", "LAN/SMB", "WebDav")
        for (proto in protocols) {
            assertTrue("JPEG on $proto", RemoteFileFetcher.supports(holder("photo.jpg", 2_000_000L, proto)))
            assertTrue("HEIC on $proto", RemoteFileFetcher.supports(holder("shot.heic", 4_000_000L, proto)))
            assertTrue("SVG on $proto", RemoteFileFetcher.supports(holder("icon.svg", 50_000L, proto)))
            assertTrue("PDF on $proto", RemoteFileFetcher.supports(holder("report.pdf", 12_000_000L, proto)))
            // Large videos (> 1 GB) must be supported via random-access range reads
            assertTrue("Large MP4 on $proto", RemoteFileFetcher.supports(holder("movie.mp4", 2_500_000_000L, proto)))
            assertTrue("MKV on $proto", RemoteFileFetcher.supports(holder("clip.mkv", 800_000_000L, proto)))
        }
    }

    @Test
    fun respectsShowThumbnailsToggleAndSizeCaps() {
        assertFalse(RemoteFileFetcher.supports(holder("photo.jpg", 1_000_000L, showThumbnails = false)))
        assertFalse(RemoteFileFetcher.supports(holder("movie.mp4", 10_000_000L, showThumbnails = false)))
        assertFalse(RemoteFileFetcher.supports(holder("report.pdf", 1_000_000L, showThumbnails = false)))

        // Folders are skipped; unknown size (0L) is allowed for WebDAV servers that omit getcontentlength
        assertFalse(RemoteFileFetcher.supports(holder("dir.jpg", 1024L, isDir = true)))
        assertTrue(RemoteFileFetcher.supports(holder("photo.jpg", 0L, type = "WebDav")))
        assertTrue(RemoteFileFetcher.supports(holder("movie.mp4", 0L, type = "WebDav")))

        // Size caps for full-download formats
        assertFalse(RemoteFileFetcher.supports(holder("huge.png", 30L * 1024 * 1024)))
        assertFalse(RemoteFileFetcher.supports(holder("huge.pdf", 60L * 1024 * 1024)))

        // Non-media files are not handled by RemoteFileFetcher
        assertFalse(RemoteFileFetcher.supports(holder("archive.zip", 1_000_000L)))
        assertFalse(RemoteFileFetcher.supports(holder("notes.txt", 1_000L)))
    }
}
