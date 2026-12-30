package com.techflyers.compose.file.explorer.common

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

/**
 * Helper for building `ACTION_VIEW` and `ACTION_SEND` intents and choosers
 * that reliably propagate `FLAG_GRANT_READ_URI_PERMISSION` (and write when set)
 * via both intent flags and `ClipData` so receiving apps can open `content://` fds.
 */
object IntentUriHelper {

    fun toShareableUri(context: Context, uri: Uri): Uri {
        if (uri.scheme != "file") return uri
        val path = uri.path ?: return uri
        val file = File(path)
        if (!file.exists()) return uri
        return try {
            FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        } catch (_: Exception) {
            uri
        }
    }

    fun resolveMimeType(context: Context, uri: Uri, fallback: String = "*/*"): String {
        val fromResolver = try {
            context.contentResolver.getType(uri)
        } catch (_: Exception) {
            null
        }
        if (!fromResolver.isNullOrBlank() && fromResolver != "*/*") {
            return fromResolver
        }
        val pathOrLast = uri.lastPathSegment ?: uri.path ?: ""
        val fromName = resolveMimeTypeForFileName(pathOrLast, fallback = "")
        if (fromName.isNotEmpty()) return fromName
        return fromResolver?.takeIf { it.isNotBlank() } ?: fallback
    }

    internal fun extractExtension(fileName: String): String {
        val leaf = fileName.substringAfterLast('/').substringAfterLast('\\')
        val dot = leaf.lastIndexOf('.')
        if (dot <= 0 || dot == leaf.lastIndex) return ""
        return leaf.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun resolveMimeTypeForFileName(
        fileName: String,
        fallback: String = "*/*",
        mimeLookup: (String) -> String? = { ext -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) }
    ): String {
        val ext = extractExtension(fileName)
        if (ext.isNotEmpty()) {
            val fromMap = mimeLookup(ext)
            if (!fromMap.isNullOrBlank()) return fromMap
        }
        return fallback
    }

    internal fun computeChooserGrantFlags(existingFlags: Int): Int =
        (existingFlags and (
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )) or Intent.FLAG_GRANT_READ_URI_PERMISSION

    fun buildViewIntent(
        uri: Uri,
        mimeType: String,
        extraFlags: Int = 0
    ): Intent {
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or extraFlags)
        }
    }

    fun createGrantingChooser(
        intent: Intent,
        title: CharSequence? = null,
        extraFlags: Int = 0
    ): Intent {
        val grantFlags = computeChooserGrantFlags(intent.flags)
        if (intent.clipData == null) {
            val uri = intent.data ?: extractStreamUri(intent)
            if (uri != null) {
                intent.clipData = ClipData.newRawUri(null, uri)
            } else {
                val list = extractStreamUriList(intent)
                if (!list.isNullOrEmpty()) {
                    val clip = ClipData.newRawUri(null, list.first())
                    for (i in 1 until list.size) {
                        clip.addItem(ClipData.Item(list[i]))
                    }
                    intent.clipData = clip
                }
            }
        }
        intent.addFlags(grantFlags)
        return Intent.createChooser(intent, title).apply {
            if (intent.clipData != null) {
                clipData = intent.clipData
            }
            addFlags(grantFlags or extraFlags)
        }
    }

    fun ensureShareGrant(intent: Intent) {
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (intent.clipData == null) {
            val single = extractStreamUri(intent)
            if (single != null) {
                intent.clipData = ClipData.newRawUri(null, single)
            } else {
                val list = extractStreamUriList(intent)
                if (!list.isNullOrEmpty()) {
                    val clip = ClipData.newRawUri(null, list.first())
                    for (i in 1 until list.size) {
                        clip.addItem(ClipData.Item(list[i]))
                    }
                    intent.clipData = clip
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractStreamUri(intent: Intent): Uri? {
        return try {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun extractStreamUriList(intent: Intent): ArrayList<Uri>? {
        return try {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
        } catch (_: Exception) {
            null
        }
    }
}
