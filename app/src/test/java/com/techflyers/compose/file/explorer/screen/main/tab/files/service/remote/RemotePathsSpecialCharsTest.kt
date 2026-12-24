package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

import org.junit.Assert.assertEquals
import org.junit.Test

class RemotePathsSpecialCharsTest {

    @Test
    fun remotePathsPreserveHashAndPercentCharacters() {
        val dir = RemotePaths.join("/Share", "Reports #1 (50%)")
        assertEquals("/Share/Reports #1 (50%)", dir)
        assertEquals("Reports #1 (50%)", RemotePaths.name(dir))
        assertEquals("/Share", RemotePaths.parent(dir))

        val file = RemotePaths.join(dir, "budget #2 100%.pdf")
        assertEquals("/Share/Reports #1 (50%)/budget #2 100%.pdf", file)
        assertEquals("budget #2 100%.pdf", RemotePaths.name(file))
        assertEquals(dir, RemotePaths.parent(file))
    }

    @Test
    fun lanResolveCombinedPathPreservesHashAndPercent() {
        val conn = NetworkConnectionModel(
            id = "smb1",
            name = "NAS",
            type = "LAN/SMB",
            host = "192.168.1.10",
            port = 445,
            username = "user",
            password = "pw",
            rootPath = "/Share"
        )
        val resolved = LanRemoteClient.resolveCombinedPath(conn, "/Share/Reports #1 (50%)/file %23.txt")
        assertEquals("Share/Reports #1 (50%)/file %23.txt", resolved)
        assertEquals("/Share/Reports #1 (50%)", LanRemoteClient.listingParent(conn, "/Share/Reports #1 (50%)"))
    }
}
