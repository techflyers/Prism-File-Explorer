package com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class TessDataManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun fakeClient(payload: ByteArray, code: Int = 200): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Error")
                    .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()

    @Test
    fun pinnedConstantsAreHttpsAndValidSha256() {
        assertTrue(TessDataManager.ENG_TRAINEDDATA_URL.startsWith("https://"))
        assertTrue(TessDataManager.ENG_TRAINEDDATA_URL.contains("/4.1.0/eng.traineddata"))
        assertEquals(4_113_088L, TessDataManager.ENG_TRAINEDDATA_SIZE_BYTES)
        assertTrue(Regex("^[0-9a-f]{64}$").matches(TessDataManager.ENG_TRAINEDDATA_SHA256))
    }

    @Test
    fun downloadVerifiedAcceptsMatchingBytesAndDigest() {
        val payload = "TESSDATA_SAMPLE_".repeat(100).toByteArray()
        val dir = tempFolder.newFolder("tess_ok")
        val part = File(dir, "eng.traineddata.part")
        val dest = File(dir, "eng.traineddata")

        TessDataManager.downloadVerified(
            url = "https://example.test/eng.traineddata",
            expectedSize = payload.size.toLong(),
            expectedSha256 = sha256Hex(payload),
            partFile = part,
            destFile = dest,
            httpClient = fakeClient(payload)
        )

        assertTrue(dest.isFile)
        assertFalse(part.exists())
        assertArrayEquals(payload, dest.readBytes())
    }

    @Test
    fun downloadVerifiedRejectsNonHttpsOversizedAndTampered() {
        val payload = ByteArray(1024) { 0x5A }
        val dir = tempFolder.newFolder("tess_bad")
        val part = File(dir, "eng.traineddata.part")
        val dest = File(dir, "eng.traineddata")

        assertThrows(IOException::class.java) {
            TessDataManager.downloadVerified(
                url = "http://example.test/eng.traineddata",
                expectedSize = payload.size.toLong(),
                expectedSha256 = sha256Hex(payload),
                partFile = part,
                destFile = dest,
                httpClient = fakeClient(payload)
            )
        }
        assertThrows(IOException::class.java) {
            TessDataManager.downloadVerified(
                url = "https://example.test/eng.traineddata",
                expectedSize = 512L,
                expectedSha256 = sha256Hex(payload),
                partFile = part,
                destFile = dest,
                httpClient = fakeClient(payload)
            )
        }
        assertThrows(IOException::class.java) {
            TessDataManager.downloadVerified(
                url = "https://example.test/eng.traineddata",
                expectedSize = payload.size.toLong(),
                expectedSha256 = "0".repeat(64),
                partFile = part,
                destFile = dest,
                httpClient = fakeClient(payload)
            )
        }
        assertFalse(dest.exists())
    }
}
