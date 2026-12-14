package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

import org.junit.Assert.assertEquals
import org.junit.Test

class LanRemoteClientPathTest {
    private fun conn(host: String, rootPath: String = "/", port: Int = 445) =
        NetworkConnectionModel(
            id = "t", name = "t", type = "LAN/SMB", host = host, port = port,
            username = "u", password = "p", rootPath = rootPath
        )

    /** Mimics the UI: list [path], then open the child [name] using the path listDirectory gave it. */
    private fun child(c: NetworkConnectionModel, path: String, name: String) =
        "${LanRemoteClient.listingParent(c, path)}/$name"

    /** "share/sub/path" as handed to smbj (share = first segment); names are never decoded. */
    private fun smbPath(c: NetworkConnectionModel, path: String) = LanRemoteClient.resolveCombinedPath(c, path)

    @Test
    fun shareInHostField_subfolderWithSpaces() {
        val c = conn("\\\\SERVER\\share")
        assertEquals("share", smbPath(c, "/"))
        val sub = child(c, "/", "Andy Weir")
        assertEquals("/share/Andy Weir", sub)
        assertEquals("share/Andy Weir", smbPath(c, sub))
    }

    @Test
    fun shareAndBasePathInRootField() {
        val c = conn("SERVER", rootPath = "/share/Books")
        assertEquals("share/Books", smbPath(c, "/"))
        val sub = child(c, "/", "Andy Weir")
        assertEquals("/share/Books/Andy Weir", sub)
        assertEquals("share/Books/Andy Weir", smbPath(c, sub))
    }

    @Test
    fun subSubfolder_keepsShareOnceAndSpecialCharsRaw() {
        val c = conn("smb://SERVER/share")
        val sub = child(c, "/", "Gabriel García Márquez")
        val subSub = child(c, sub, "The Egg and Other Stories [2017]")
        assertEquals("/share/Gabriel García Márquez/The Egg and Other Stories [2017]", subSub)
        assertEquals("share/Gabriel García Márquez/The Egg and Other Stories [2017]", smbPath(c, subSub))
        assertEquals(
            "share/Gabriel García Márquez/The Egg and Other Stories [2017]/notes, v1.txt",
            smbPath(c, "$subSub/notes, v1.txt")
        )
    }

    @Test
    fun percentHashAndBengaliNamesRoundTrip() {
        val c = conn("SERVER/share")
        val names = listOf("Andy%20Weir", "100% done #1", "বাংলা ফাইল.txt")
        for (name in names) {
            assertEquals("share/$name", smbPath(c, child(c, "/", name)))
        }
    }

    @Test
    fun shareNameStartingWithHostNameIsNotTrimmed() {
        val c = conn("NAS/NASMedia")
        assertEquals("NASMedia/Andy Weir", smbPath(c, child(c, "/", "Andy Weir")))
    }

    @Test
    fun nonDefaultPortNotLeakedIntoPath() {
        val c = conn("SERVER:1445/share")
        assertEquals("share/Andy Weir", smbPath(c, child(c, "/", "Andy Weir")))
    }
}
