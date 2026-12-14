package com.techflyers.compose.file.explorer.screen.main.tab.files.search

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Text extracted from documents (PDF text, OCR, Office XML) for In Content search, gzip-compressed in [dir].
 * Entries are keyed by path, size and date, so an edited file is read again; the least recently used
 * entries are deleted once the folder passes [maxBytes].
 */
class ContentTextCache(private val dir: File, private val maxBytes: Long) {

    /** [complete] is false when only the first pages of a PDF have been read so far. */
    class Entry(val text: String, val complete: Boolean)

    fun read(file: File): Entry? {
        val entry = File(dir, key(file))
        if (!entry.isFile) return null
        return runCatching {
            GZIPInputStream(entry.inputStream()).bufferedReader().use { reader ->
                val complete = reader.readLine() == COMPLETE
                Entry(reader.readText(), complete)
            }
        }.getOrNull()?.also { entry.setLastModified(System.currentTimeMillis()) }
    }

    fun write(file: File, text: String, complete: Boolean) {
        runCatching {
            dir.mkdirs()
            val entry = File(dir, key(file))
            val tmp = File(dir, "${entry.name}.${Thread.currentThread().id}.tmp")
            GZIPOutputStream(tmp.outputStream()).bufferedWriter().use {
                it.write(if (complete) COMPLETE else PARTIAL)
                it.write("\n")
                it.write(text)
            }
            if (!tmp.renameTo(entry)) tmp.delete()
            trim()
        }
    }

    suspend fun getOrPut(file: File, extract: suspend (File) -> String): String {
        read(file)?.takeIf { it.complete }?.let { return it.text }
        val text = extract(file)
        // A stopped search can leave extraction half done (OCR swallows cancellation): don't keep that.
        currentCoroutineContext().ensureActive()
        write(file, text, complete = true)
        return text
    }

    private companion object {
        const val COMPLETE = "complete"
        const val PARTIAL = "partial"
    }

    private fun key(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("${file.absolutePath}|${file.length()}|${file.lastModified()}".toByteArray())
        return digest.joinToString("") { "%02x".format(it) } + ".gz"
    }

    private fun trim(): Unit = synchronized(this) {
        val files = dir.listFiles()?.filter { it.name.endsWith(".gz") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        // Trim to 90% so the next few writes don't each rescan the folder.
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes * 9 / 10) break
            total -= f.length()
            f.delete()
        }
    }
}
