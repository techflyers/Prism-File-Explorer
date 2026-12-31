package com.techflyers.compose.file.explorer.common

import android.os.Build
import android.os.Trace

/**
 * Lightweight zero-dependency Perfetto / systrace wrapper.
 * Slices emit only when system tracing is active (or on API < 29 guarded cleanly).
 */
object PerfTrace {
    @PublishedApi
    internal const val MAX_SECTION_LEN = 127

    fun isEnabled(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || Trace.isEnabled()
    }

    inline fun <T> trace(name: String, block: () -> T): T {
        if (!isEnabled()) return block()
        val label = if (name.length > MAX_SECTION_LEN) name.substring(0, MAX_SECTION_LEN) else name
        Trace.beginSection(label)
        return try {
            block()
        } finally {
            Trace.endSection()
        }
    }

    inline fun <T> trace(name: () -> String, block: () -> T): T {
        if (!isEnabled()) return block()
        val resolved = name()
        val label = if (resolved.length > MAX_SECTION_LEN) resolved.substring(0, MAX_SECTION_LEN) else resolved
        Trace.beginSection(label)
        return try {
            block()
        } finally {
            Trace.endSection()
        }
    }

    fun beginAsync(name: String, cookie: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val label = if (name.length > MAX_SECTION_LEN) name.substring(0, MAX_SECTION_LEN) else name
            Trace.beginAsyncSection(label, cookie)
        }
    }

    fun endAsync(name: String, cookie: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val label = if (name.length > MAX_SECTION_LEN) name.substring(0, MAX_SECTION_LEN) else name
            Trace.endAsyncSection(label, cookie)
        }
    }
}
