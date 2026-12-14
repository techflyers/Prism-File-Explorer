package com.techflyers.compose.file.explorer.screen.main.tab.files.coil

import com.techflyers.compose.file.explorer.coil.remote.RemoteFileFetcher
import com.techflyers.compose.file.explorer.coil.usb.UsbFileFetcher
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.RemoteFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.UsbFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.apkBundleFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.apkFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.audioFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.comicFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.ebookFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.imageFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.officeThumbnailFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.pdfFileType
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.FileMimeType.videoFileType

fun canUseCoil(contentHolder: ContentHolder): Boolean {
    if (contentHolder is RemoteFileHolder) return RemoteFileFetcher.supports(contentHolder)
    if (contentHolder is UsbFileHolder) return UsbFileFetcher.supports(contentHolder)
    val ext = contentHolder.extension.lowercase()
    return (contentHolder.isFile()
            && (imageFileType.contains(ext)
            || videoFileType.contains(ext)
            || audioFileType.contains(ext)
            || ext == apkFileType
            || apkBundleFileType.contains(ext)
            || ext == pdfFileType
            || officeThumbnailFileType.contains(ext)
            || comicFileType.contains(ext)
            || ebookFileType.contains(ext)
            || contentHolder.displayName.lowercase().endsWith(".fb2.zip")))
}
