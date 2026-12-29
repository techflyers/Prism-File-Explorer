package com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Manages the pinned `tessdata_fast` English traineddata model for Tesseract OCR in the `fdroid`
 * flavor. Downloads only non-executable model data over HTTPS with strict size and SHA-256 checks.
 */
object TessDataManager {

    const val DEFAULT_LANGUAGE = "eng"
    const val TESSDATA_FAST_VERSION = "4.1.0"
    const val ENG_TRAINEDDATA_URL =
        "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/$TESSDATA_FAST_VERSION/eng.traineddata"
    const val ENG_TRAINEDDATA_SIZE_BYTES = 4_113_088L
    const val ENG_TRAINEDDATA_SHA256 =
        "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"

    private val downloadMutex = Mutex()

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(false)
        .build()

    /** Parent directory passed to `TessBaseAPI.init(dataPath, language)` (must contain `tessdata/`). */
    fun baseDir(context: Context): File = File(context.noBackupFilesDir, "tesseract")

    fun tessDataDir(context: Context): File = File(baseDir(context), "tessdata")

    fun engFile(context: Context): File = File(tessDataDir(context), "$DEFAULT_LANGUAGE.traineddata")

    fun isEngAvailable(context: Context): Boolean {
        val file = engFile(context)
        return file.isFile && file.length() == ENG_TRAINEDDATA_SIZE_BYTES
    }

    /**
     * Ensures `eng.traineddata` is present and matches its pinned size and SHA-256 digest.
     * Returns the parent directory for `TessBaseAPI.init(...)`, or `null` on failure/offline.
     */
    suspend fun ensureEngDataDir(context: Context): File? = withContext(Dispatchers.IO) {
        downloadMutex.withLock {
            val base = baseDir(context)
            val dataDir = tessDataDir(context)
            val target = engFile(context)

            if (target.isFile &&
                target.length() == ENG_TRAINEDDATA_SIZE_BYTES &&
                verifySha256(target, ENG_TRAINEDDATA_SHA256)
            ) {
                return@withLock base
            }

            if (!dataDir.exists() && !dataDir.mkdirs()) {
                return@withLock null
            }
            if (target.exists()) {
                target.delete()
            }

            val partFile = File(dataDir, "$DEFAULT_LANGUAGE.traineddata.part")
            partFile.delete()
            try {
                downloadVerified(
                    url = ENG_TRAINEDDATA_URL,
                    expectedSize = ENG_TRAINEDDATA_SIZE_BYTES,
                    expectedSha256 = ENG_TRAINEDDATA_SHA256,
                    partFile = partFile,
                    destFile = target
                )
                base
            } catch (_: Exception) {
                partFile.delete()
                null
            }
        }
    }

    internal fun downloadVerified(
        url: String,
        expectedSize: Long,
        expectedSha256: String,
        partFile: File,
        destFile: File,
        httpClient: OkHttpClient = client
    ) {
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw IOException("Refusing non-HTTPS traineddata URL: $url")
        }
        val req = Request.Builder().url(url).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code} downloading $url")
            }
            val body = resp.body ?: throw IOException("Empty response body for $url")
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            val buf = ByteArray(32 * 1024)
            body.byteStream().use { input ->
                FileOutputStream(partFile).use { output ->
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        if (written + read > expectedSize) {
                            throw IOException("traineddata stream exceeded expected size ($expectedSize)")
                        }
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        written += read
                    }
                    output.fd.sync()
                }
            }
            if (written != expectedSize) {
                throw IOException("traineddata size mismatch: got $written expected $expectedSize")
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualSha.equals(expectedSha256, ignoreCase = true)) {
                throw IOException("traineddata SHA-256 mismatch: $actualSha")
            }
        }
        destFile.delete()
        if (!partFile.renameTo(destFile)) {
            partFile.copyTo(destFile, overwrite = true)
            partFile.delete()
        }
    }

    private fun verifySha256(file: File, expectedHex: String): Boolean {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(32 * 1024)
            file.inputStream().use { input ->
                while (true) {
                    val r = input.read(buf)
                    if (r == -1) break
                    digest.update(buf, 0, r)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            actual.equals(expectedHex, ignoreCase = true)
        }.getOrDefault(false)
    }
}
