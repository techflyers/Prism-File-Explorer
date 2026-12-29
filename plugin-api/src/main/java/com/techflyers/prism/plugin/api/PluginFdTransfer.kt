package com.techflyers.prism.plugin.api

import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Bounded [ParcelFileDescriptor] and stream transfer helpers for the plugin IPC data plane.
 * Keeps all cross-UID file access FD-based so plugins never receive raw filesystem paths or
 * require storage permissions.
 */
object PluginFdTransfer {
    const val DEFAULT_MAX_BYTES = 256L * 1024L * 1024L
    private const val BUFFER_BYTES = 32 * 1024

    fun openReadOnly(file: File): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)

    fun openWriteTruncate(file: File): ParcelFileDescriptor =
        ParcelFileDescriptor.open(
            file,
            ParcelFileDescriptor.MODE_CREATE or
                ParcelFileDescriptor.MODE_WRITE_ONLY or
                ParcelFileDescriptor.MODE_TRUNCATE
        )

    fun openReadWriteTruncate(file: File): ParcelFileDescriptor =
        ParcelFileDescriptor.open(
            file,
            ParcelFileDescriptor.MODE_CREATE or
                ParcelFileDescriptor.MODE_READ_WRITE or
                ParcelFileDescriptor.MODE_TRUNCATE
        )

    fun copyBounded(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long = DEFAULT_MAX_BYTES
    ): Long {
        require(maxBytes >= 0L) { "maxBytes must be non-negative: $maxBytes" }
        val buf = ByteArray(BUFFER_BYTES)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read == -1) break
            if (read > maxBytes - total) {
                throw IOException("IPC stream exceeded maximum allowed size ($maxBytes bytes)")
            }
            output.write(buf, 0, read)
            total += read
        }
        output.flush()
        return total
    }

    fun readBytesBounded(input: InputStream, maxBytes: Long): ByteArray {
        require(maxBytes in 0L..Int.MAX_VALUE.toLong()) { "maxBytes out of range: $maxBytes" }
        val out = ByteArrayOutputStream()
        copyBounded(input, out, maxBytes)
        return out.toByteArray()
    }

    fun copyFdToFile(
        pfd: ParcelFileDescriptor,
        dest: File,
        maxBytes: Long = DEFAULT_MAX_BYTES
    ): Long {
        return try {
            pfd.use { fd ->
                ParcelFileDescriptor.AutoCloseInputStream(fd).use { input ->
                    FileOutputStream(dest).use { output ->
                        val copied = copyBounded(input, output, maxBytes)
                        output.fd.sync()
                        copied
                    }
                }
            }
        } catch (t: Throwable) {
            dest.delete()
            throw t
        }
    }

    fun copyFileToFd(
        src: File,
        pfd: ParcelFileDescriptor,
        maxBytes: Long = DEFAULT_MAX_BYTES
    ): Long {
        if (src.length() > maxBytes) {
            runCatching { pfd.close() }
            throw IOException("Source file exceeds maximum allowed IPC size ($maxBytes bytes)")
        }
        return pfd.use { fd ->
            src.inputStream().use { input ->
                ParcelFileDescriptor.AutoCloseOutputStream(fd).use { output ->
                    copyBounded(input, output, maxBytes)
                }
            }
        }
    }

    fun readFdBytesBounded(pfd: ParcelFileDescriptor, maxBytes: Long): ByteArray =
        pfd.use { fd ->
            ParcelFileDescriptor.AutoCloseInputStream(fd).use { input ->
                readBytesBounded(input, maxBytes)
            }
        }

    fun writeFdBytes(
        pfd: ParcelFileDescriptor,
        bytes: ByteArray,
        maxBytes: Long = DEFAULT_MAX_BYTES
    ) {
        if (bytes.size.toLong() > maxBytes) {
            runCatching { pfd.close() }
            throw IOException("Payload exceeds maximum allowed IPC size ($maxBytes bytes)")
        }
        pfd.use { fd ->
            ParcelFileDescriptor.AutoCloseOutputStream(fd).use { output ->
                output.write(bytes)
                output.flush()
            }
        }
    }
}
