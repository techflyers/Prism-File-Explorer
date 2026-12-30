package com.techflyers.compose.file.explorer.saf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafRootStoreTest {

    @Test
    fun serializesAndParsesRootEntriesRoundTrip() {
        val roots = listOf(
            SafRootEntry(
                id = "id-1",
                displayName = "Termux",
                treeUri = "content://com.termux.documents/tree/%2Fdata%2Fdata%2Fcom.termux%2Ffiles%2Fhome",
                authority = "com.termux.documents",
                addedAt = 1700000000000L
            ),
            SafRootEntry(
                id = "id-2",
                displayName = "USB OTG",
                treeUri = "content://com.android.externalstorage.documents/tree/1234-5678%3A",
                authority = "com.android.externalstorage.documents",
                addedAt = 1700000001000L
            )
        )
        val json = SafRootStore.serializeRoots(roots)
        val parsed = SafRootStore.parseRootsJson(json)
        assertEquals(roots, parsed)
    }

    @Test
    fun handlesEmptyAndCorruptJsonGracefully() {
        assertTrue(SafRootStore.parseRootsJson("").isEmpty())
        assertTrue(SafRootStore.parseRootsJson("{not json").isEmpty())
    }
}
