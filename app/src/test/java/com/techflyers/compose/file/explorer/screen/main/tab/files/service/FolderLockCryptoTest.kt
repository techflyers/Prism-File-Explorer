package com.techflyers.compose.file.explorer.screen.main.tab.files.service

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

class FolderLockCryptoTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val key = FolderLockStore.deriveKeyV2("1234", "00112233445566778899aabbccddeeff")
    private val headerLen = "PRISM_LOCK_ENC_V2".length + 16

    private fun fileWith(name: String, bytes: ByteArray): File =
        tmp.newFile(name).apply { writeBytes(bytes); setLastModified(1_600_000_000_000L) }

    @Test
    fun roundTripLargeAndSmall() {
        for ((name, size) in listOf("big.bin" to 300_000, "small.txt" to 5)) {
            val plain = Random(size).nextBytes(size)
            val f = fileWith(name, plain)

            assertTrue(FolderLockStore.encryptFileV2(f, key))
            val enc = f.readBytes()
            assertEquals(size + headerLen, enc.size)
            assertEquals(1_600_000_000_000L, f.lastModified())
            // Encrypting again is a no-op.
            assertTrue(FolderLockStore.encryptFileV2(f, key))
            assertArrayEquals(enc, f.readBytes())

            assertTrue(FolderLockStore.decryptFileV2(f, key))
            assertArrayEquals(plain, f.readBytes())
            assertEquals(1_600_000_000_000L, f.lastModified())
            assertFalse(FolderLockStore.decryptFileV2(f, key))
        }
        assertTrue(tmp.root.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun ciphertextDiffersBeyond64KB() {
        val plain = ByteArray(200_000) { 7 }
        val f = fileWith("zeros.bin", plain)
        FolderLockStore.encryptFileV2(f, key)
        val body = f.readBytes().copyOfRange(headerLen + 65536, headerLen + plain.size)
        assertFalse(body.contentEquals(plain.copyOfRange(65536, plain.size)))
        assertTrue(body.count { it == 7.toByte() } < body.size / 100)
    }

    @Test
    fun equalFilesGetDifferentCiphertexts() {
        val plain = Random(1).nextBytes(10_000)
        val a = fileWith("a.bin", plain)
        val b = fileWith("b.bin", plain)
        FolderLockStore.encryptFileV2(a, key)
        FolderLockStore.encryptFileV2(b, key)
        assertFalse(a.readBytes().contentEquals(b.readBytes()))
    }

    @Test
    fun diskMetaSurvivesReinstallAndFolderMove() {
        val lockedDir = tmp.newFolder("vault_dir")
        val nestedDir = File(lockedDir, "sub/inner").apply { mkdirs() }
        val secretFile = File(nestedDir, "note.txt").apply { writeBytes("top secret".toByteArray()) }

        val salt = "00112233445566778899aabbccddeeff"
        val entry = FolderLockEntry(
            path = "/old/device/path/vault_dir",
            salt = salt,
            hash = "deadbeef",
            type = FolderLockType.PIN,
            isEncrypted = true,
            autoEncryptedBySize = false,
            folderSizeBytes = 10L,
            encryptedFileCount = 1,
            version = FolderLockStore.CURRENT_VERSION
        )
        FolderLockStore.writeDiskMeta(lockedDir, entry)
        assertTrue(FolderLockStore.encryptFileV2(secretFile, FolderLockStore.deriveKeyV2("1234", salt)))

        // Simulate reinstall / moved directory: discover from folder, nested subfolder, and child file.
        val fromFolder = FolderLockStore.discoverDiskLock(lockedDir.absolutePath)
        val fromSub = FolderLockStore.discoverDiskLock(nestedDir.absolutePath)
        val fromFile = FolderLockStore.discoverDiskLock(secretFile.absolutePath)
        assertNotNull(fromFolder)
        assertEquals(lockedDir.absolutePath, fromFolder!!.path)
        assertEquals(salt, fromFolder.salt)
        assertEquals(FolderLockType.PIN, fromFolder.type)
        assertTrue(fromFolder.isEncrypted)
        assertEquals(FolderLockStore.CURRENT_VERSION, fromFolder.version)
        assertEquals(fromFolder, fromSub)
        assertEquals(fromFolder, fromFile)

        // Outside directory is not matched.
        assertNull(FolderLockStore.discoverDiskLock(tmp.root.absolutePath))

        // Decryption succeeds using the recovered salt.
        assertTrue(FolderLockStore.decryptFileV2(secretFile, FolderLockStore.deriveKeyV2("1234", fromFolder.salt)))
        assertEquals("top secret", secretFile.readText())
    }
}
