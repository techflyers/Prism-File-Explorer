package com.techflyers.compose.file.explorer.screen.viewer.image.misc

import java.io.File
import java.util.Locale

internal object ImageErrorPolicy {
    private val BUILTIN_STANDARD_EXTENSIONS = setOf(
        "jpg", "jpeg", "jpe", "png", "webp", "gif", "bmp", "wbmp",
        "heic", "heif", "avif", "jxl", "svg", "svgz", "ico"
    )

    fun extractExtension(nameOrPathOrUri: String?): String {
        val raw = nameOrPathOrUri?.substringBefore('?')?.substringBefore('#').orEmpty()
        val lastSegment = raw.substringAfterLast('/').substringAfterLast('\\')
        val ext = lastSegment.substringAfterLast('.', "")
        return if (ext == lastSegment) "" else ext.lowercase(Locale.ROOT)
    }

    fun isBuiltInStandardExtension(ext: String): Boolean =
        ext.lowercase(Locale.ROOT) in BUILTIN_STANDARD_EXTENSIONS

    /**
     * Suppresses "Download ImageMagick" prompts for 0-byte files and for standard built-in image
     * extensions (JPEG, PNG, WebP, GIF, HEIC, AVIF, JXL, etc.) so damaged files fail straight to
     * the close dialog rather than nagging for an optional addon.
     */
    fun shouldPromptMagickDownload(
        extension: String,
        isEmptyFile: Boolean,
        isMagickInstalled: Boolean,
        magickFallbackPolicy: Int,
        explicitMagickRequested: Boolean
    ): Boolean {
        if (isEmptyFile || isMagickInstalled || magickFallbackPolicy == 2) return false
        if (explicitMagickRequested) return true
        return magickFallbackPolicy == 0 && !isBuiltInStandardExtension(extension)
    }

    fun isEmptyLocalFile(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val file = File(path)
        return file.exists() && file.isFile && file.length() <= 0L
    }

    fun formatReadableError(rawMessage: String?, isEmptyFile: Boolean = false): String {
        if (isEmptyFile) {
            return "This image file is empty (0 bytes)."
        }
        val cleaned = rawMessage?.trim().orEmpty()
        if (cleaned.isBlank()) {
            return "This image file could not be opened. It may be corrupted or in an unsupported format."
        }
        val lower = cleaned.lowercase(Locale.ROOT)
        return when {
            lower.contains("crashed while processing") ||
                lower.contains("timed out while processing") ||
                lower.contains("blocked for this damaged") ||
                lower.contains("ghostscript") -> cleaned
            lower.contains("empty") && lower.contains("0 byte") -> cleaned
            lower.contains("imagedecoder\$decodeexception") ||
                lower.contains("failed to create image decoder") ||
                lower.contains("unable to decode") ||
                lower.contains("decode returned null") ->
                "This image file could not be opened. It may be corrupted or damaged."
            lower.contains("outofmemory") || lower.contains("too large") ->
                "This image is too large or malformed to open safely."
            lower.contains("filenotfound") || lower.contains("enoent") || lower.contains("no such file") ->
                "This image file could not be found."
            (lower.contains("securityexception") || lower.contains("permission") || lower.contains("eacces")) &&
                !lower.contains("not trusted") && !lower.contains("caller uid") && !lower.contains("plugin") ->
                "Permission was denied while trying to open this image."
            else -> cleaned
        }
    }
}
