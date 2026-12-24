package com.techflyers.compose.file.explorer.screen.viewer.image.misc

import android.graphics.BitmapFactory
import android.net.Uri
import com.anggrayudi.storage.extension.toDocumentFile
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.toFormattedDate
import com.techflyers.compose.file.explorer.common.toFormattedSize
import com.techflyers.compose.file.explorer.screen.viewer.image.ImageViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickEngine
import java.io.File

// Data class for image information
data class ImageInfo(
    val name: String,
    val size: String,
    val dimensions: String,
    val format: String,
    val lastModified: String,
    val path: String
) {
    companion object {
        // Helper function to extract image information
        fun extractImageInfo(
            uri: Uri,
            width: String = "",
            height: String = "",
            explicitPath: String? = null
        ): ImageInfo {
            val resolvedPath = runCatching {
                explicitPath?.takeIf { File(it).isFile }
                    ?: ImageViewerActivity.resolveFilePath(globalClass, uri)
            }.getOrNull()

            val file = resolvedPath?.let { File(it) }
            val docFile = if (file == null || !file.exists()) {
                runCatching { uri.toDocumentFile(globalClass) }.getOrNull()
            } else {
                null
            }

            val name = runCatching {
                file?.name ?: docFile?.name ?: uri.lastPathSegment
            }.getOrNull() ?: emptyString
            val size = runCatching {
                (file?.length() ?: docFile?.length() ?: 0L).toFormattedSize()
            }.getOrElse { 0L.toFormattedSize() }
            val lastModified = runCatching {
                (file?.lastModified() ?: docFile?.lastModified() ?: 0L).toFormattedDate()
            }.getOrElse { 0L.toFormattedDate() }
            val path = file?.absolutePath ?: uri.path.orEmpty()

            val notAvailable = globalClass.getString(R.string.not_available)
            val format = file?.extension?.uppercase()?.takeIf { it.isNotEmpty() }
                ?: runCatching {
                    globalClass.contentResolver.getType(uri)
                        ?.substringAfter("image/", notAvailable)
                        ?.uppercase()
                }.getOrNull()
                ?: notAvailable

            val (w, h) = if (width.isNotEmpty() && height.isNotEmpty()) {
                width to height
            } else {
                decodeDimensions(uri, file)
            }

            val dimensions = if (w.isNotEmpty() && h.isNotEmpty()) {
                "$w × $h"
            } else {
                globalClass.getString(R.string.unknown)
            }

            return ImageInfo(
                name = name,
                size = size,
                dimensions = dimensions,
                format = format,
                lastModified = lastModified,
                path = path
            )
        }

        private fun decodeDimensions(uri: Uri, file: File?): Pair<String, String> {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            try {
                if (file != null && file.exists()) {
                    if (file.length() <= 0L) return "" to ""
                    BitmapFactory.decodeFile(file.absolutePath, options)
                } else {
                    globalClass.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, options)
                    }
                }
                if (options.outWidth > 0 && options.outHeight > 0) {
                    return options.outWidth.toString() to options.outHeight.toString()
                }
            } catch (_: Throwable) {
            }
            if (file != null && file.exists() && file.length() > 0L && MagickEngine.isEngineAvailable(globalClass)) {
                try {
                    MagickEngine.pingFileBlocking(globalClass, file)?.let { meta ->
                        if (meta.width > 0 && meta.height > 0) {
                            return meta.width.toString() to meta.height.toString()
                        }
                    }
                } catch (_: Throwable) {
                }
            }
            return "" to ""
        }
    }
}