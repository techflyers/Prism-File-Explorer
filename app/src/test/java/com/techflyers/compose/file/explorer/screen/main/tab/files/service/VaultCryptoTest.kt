package com.techflyers.compose.file.explorer.screen.main.tab.files.service

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.DataOutputStream
import java.security.MessageDigest
import kotlin.random.Random

class VaultCryptoTest {
    @get:Rule val tmp = TemporaryFolder()

    private val password = "1234"

    @Test
    fun roundTripEncryptsWholeFile() {
        val plain = Random(42).nextBytes(100_000)
        val src = tmp.newFile("src.bin").apply { writeBytes(plain) }
        val locked = tmp.root.resolve("locked.nfv")

        VaultService.encryptToVaultFile(src, locked, password, mapOf("size" to plain.size.toLong(), "name" to "src.bin"))

        val lockedBytes = locked.readBytes()
        assertEquals("NFILE_VAULT_V2", String(lockedBytes, 0, 14, Charsets.UTF_8))
        assertFalse(tmp.root.resolve("locked.nfv.tmp").exists())
        // Bytes past 8 KB must no longer appear in plaintext anywhere in the locked file.
        val tail = plain.copyOfRange(8192, 8192 + 64)
        assertFalse(lockedBytes.indexOf(tail) >= 0)

        val (meta, data) = VaultService.openVaultFile(locked, password)
        assertEquals("src.bin", meta["name"])
        assertArrayEquals(plain, data.use { it.readBytes() })
    }

    @Test(expected = Exception::class)
    fun wrongPasswordFails() {
        val src = tmp.newFile("s.bin").apply { writeBytes(ByteArray(20_000) { 7 }) }
        val locked = tmp.root.resolve("l.nfv")
        VaultService.encryptToVaultFile(src, locked, password, mapOf("size" to 20_000L))
        VaultService.openVaultFile(locked, "wrong").second.use { it.readBytes() }
    }

    @Test
    fun legacyXorFileStillOpens() {
        val plain = Random(7).nextBytes(20_000)
        val metaBytes = """{"name":"old.bin","size":${plain.size}}""".toByteArray()
        val legacy = tmp.root.resolve("old.nfv")
        DataOutputStream(legacy.outputStream()).use { out ->
            out.write("NFILE_VAULT_V1".toByteArray())
            out.writeInt(metaBytes.size)
            out.write(legacyXor(metaBytes))
            out.write(legacyXor(plain.copyOfRange(0, 8192)))
            out.write(plain, 8192, plain.size - 8192)
        }

        val (meta, data) = VaultService.openVaultFile(legacy, password)
        assertEquals("old.bin", meta["name"])
        assertArrayEquals(plain, data.use { it.readBytes() })
    }

    // Mirrors the old deriveKey + xorBytes scheme to build a V1 fixture.
    private fun legacyXor(bytes: ByteArray): ByteArray {
        val hash = MessageDigest.getInstance("SHA-256").digest(password.toByteArray())
        return ByteArray(bytes.size) { i ->
            val k = (hash[i % hash.size].toInt() and 0xFF) xor (i and 0xFF)
            (bytes[i].toInt() xor k).toByte()
        }
    }

    private fun ByteArray.indexOf(needle: ByteArray): Int {
        outer@ for (i in 0..size - needle.size) {
            for (j in needle.indices) if (this[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
