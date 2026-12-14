package com.techflyers.compose.file.explorer.common

import com.techflyers.compose.file.explorer.screen.main.startup.PlusButtonOverride
import com.techflyers.compose.file.explorer.screen.main.startup.StartupTabType
import com.techflyers.compose.file.explorer.screen.main.startup.StartupTabs
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.CustomFilterItem
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.FolderLockEntry
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.FolderLockType
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.NetworkConnectionModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

/** JSON strings below are what the old Gson-based code wrote; they must still decode. */
class LegacyJsonCompatTest {

    @Test
    fun startupTabsFromGson() {
        val id = "0b6f6c5e-6d0a-4c39-9f43-2c0d1f7b9a11"
        val json = """
            {
              "tabs": [
                {"type": "FILES", "extra": "/storage/emulated/0/Download", "id": "$id", "isPinned": true},
                {"type": "HOME", "extra": ""}
              ],
              "plusButtonOverride": "CUSTOM_FOLDER",
              "plusButtonCustomPath": "/sdcard/Music",
              "selectedTabIndex": 1
            }
        """.trimIndent()

        val tabs = fromJson<StartupTabs>(json)!!
        assertEquals(StartupTabType.FILES, tabs.tabs[0].type)
        assertEquals(UUID.fromString(id), tabs.tabs[0].id)
        assertEquals(true, tabs.tabs[0].isPinned)
        assertNotNull(tabs.tabs[1].id) // missing id gets a fresh one instead of null
        assertEquals(PlusButtonOverride.CUSTOM_FOLDER, tabs.plusButtonOverride)
        assertEquals(1, tabs.selectedTabIndex)

        // Oldest format: only the tab list, plus an explicit null and an unknown enum later on.
        val legacy = fromJson<StartupTabs>("""{"tabs":[{"type":"APPS","extra":""}],"plusButtonOverride":null}""")!!
        assertNull(legacy.plusButtonOverride)
        assertEquals(0, legacy.selectedTabIndex)
        assertEquals(
            PlusButtonOverride.DEFAULT,
            fromJson<StartupTabs>("""{"tabs":[],"plusButtonOverride":"GONE"}""")!!.plusButtonOverride
        )

        assertEquals(tabs, fromJson<StartupTabs>(tabs.toJson()))
    }

    @Test
    fun folderLocksFromGson() {
        // Written before `version` and the encryption fields existed.
        val json = """[{"path":"/storage/emulated/0/Private","salt":"abc","hash":"def","type":"PATTERN","extra":1}]"""
        val entry = fromJson<List<FolderLockEntry>>(json)!!.single()
        assertEquals(FolderLockType.PATTERN, entry.type)
        assertEquals(false, entry.isEncrypted)
        assertEquals(1, entry.version) // legacy format, same branch as the 0 Gson produced

        val v2 = """[{"path":"/p","salt":"s","hash":"h","type":"PIN","isEncrypted":true,"autoEncryptedBySize":false,"folderSizeBytes":123456789012,"encryptedFileCount":3,"version":2}]"""
        val e2 = fromJson<List<FolderLockEntry>>(v2)!!.single()
        assertEquals(123456789012L, e2.folderSizeBytes)
        assertEquals(2, e2.version)
        assertEquals(listOf(e2), fromJson<List<FolderLockEntry>>(listOf(e2).toJson()))
    }

    @Test
    fun networkConnectionFromFirstVersion() {
        val json = """[{"id":"1","name":"NAS","type":"LAN/SMB","host":"10.0.0.2","port":445,"username":"me","password":"enc:v1:xyz"}]"""
        val conn = fromJson<List<NetworkConnectionModel>>(json)!!.single()
        assertEquals("/", conn.rootPath)
        assertEquals("http", conn.protocol)
        assertEquals(true, conn.effectiveSmbEnableSmb2)
        assertEquals(15, conn.effectiveConnectTimeoutSec)
    }

    @Test
    fun categoryFilterMapFromGson() {
        val json = """{"3":[{"id":"img_png","name":"PNG","extensions":["png"],"isEnabled":false}]}"""
        val map = fromJson<Map<String, List<CustomFilterItem>>>(json)!!
        assertEquals(false, map["3"]!!.single().isEnabled)
    }

    @Test
    fun badStoredValueFallsBackToNull() {
        assertNull(fromJson<StartupTabs>(""))
        assertNull(fromJson<StartupTabs>("not json"))
        assertNull(fromJson<List<String>>("""{"a":1}"""))
    }
}
