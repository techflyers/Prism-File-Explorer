package com.techflyers.compose.file.explorer.screen.main.tab.files.coil

import android.content.Context
import coil3.request.ImageRequest
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.coil.image.MagickImageDecoder
import com.techflyers.compose.file.explorer.coil.remote.RemoteFileFetcher
import com.techflyers.compose.file.explorer.coil.usb.UsbFileFetcher
import com.techflyers.compose.file.explorer.coil.zip.ZipFileFetcher
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.RemoteFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.UsbFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ZipFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.apkBundleFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.apkFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.audioFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.builtInThumbnailImageExtensions
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.comicFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.ebookFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.magickThumbnailImageExtensions
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.officeThumbnailFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.pdfFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.videoFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.shizuku.ShizukuFileHolder
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickEngine
import java.io.File
import java.util.Locale

fun canUseCoil(contentHolder: ContentHolder): Boolean {
    if (!contentHolder.isFile() || !contentHolder.canRead) return false
    if (contentHolder.isSymbolicLink && contentHolder.isSymbolicLinkBroken) return false
    if (contentHolder is RemoteFileHolder) return RemoteFileFetcher.supports(contentHolder)
    if (contentHolder is UsbFileHolder) return UsbFileFetcher.supports(contentHolder)
    if (contentHolder is ZipFileHolder) return ZipFileFetcher.supports(contentHolder)
    if (contentHolder is LocalFileHolder && contentHolder.size <= 0L) return false
    if (contentHolder is ShizukuFileHolder) {
        val direct = File(contentHolder.uniquePath)
        if (!direct.isFile || !direct.canRead() || direct.length() <= 0L) return false
    }

    val ext = contentHolder.extension.lowercase(Locale.ROOT)
    val allowMagickThumbs = MagickImageDecoder.canDecodeSpecialtyThumbnails(globalClass)
    return isImageExtensionThumbnailable(ext, contentHolder.size, allowMagickThumbs) ||
        videoFileType.contains(ext) ||
        audioFileType.contains(ext) ||
        ext == apkFileType ||
        apkBundleFileType.contains(ext) ||
        ext == pdfFileType ||
        officeThumbnailFileType.contains(ext) ||
        comicFileType.contains(ext) ||
        ebookFileType.contains(ext) ||
        contentHolder.displayName.lowercase(Locale.ROOT).endsWith(".fb2.zip")
}

internal fun isImageExtensionThumbnailable(
    ext: String,
    fileSizeBytes: Long,
    allowMagickSpecialtyThumbs: Boolean
): Boolean {
    val lower = ext.lowercase(Locale.ROOT)
    if (lower in builtInThumbnailImageExtensions) return true
    if (lower in magickThumbnailImageExtensions) {
        return allowMagickSpecialtyThumbs &&
            fileSizeBytes in 1L..MagickImageDecoder.MAX_THUMBNAIL_FILE_BYTES
    }
    return false
}

fun thumbnailGateVersion(): Int {
    val prefs = globalClass.preferencesManager
    val magickRev = MagickEngine.installedRevision
    return ((if (prefs.magickThumbnailPreviews) 1 else 0) shl 20) xor
        (prefs.imageDecoderMode shl 16) xor
        (prefs.magickFallbackPolicy shl 12) xor
        magickRev
}

fun buildThumbnailImageRequest(
    context: Context,
    data: Any,
    maxDimensionPx: Int = MagickImageDecoder.MAX_THUMBNAIL_DIM
): ImageRequest {
    val bounded = maxDimensionPx.coerceIn(64, MagickImageDecoder.MAX_THUMBNAIL_DIM)
    return ImageRequest.Builder(context)
        .data(data)
        .size(bounded, bounded)
        .apply {
            extras[MagickImageDecoder.IS_THUMBNAIL_KEY] = true
        }
        .build()
}
