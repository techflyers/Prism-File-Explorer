package com.techflyers.compose.file.explorer.screen.main.tab.files.holder

import android.content.Context
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.showMsg
import com.techflyers.compose.file.explorer.common.toFormattedDate
import com.techflyers.compose.file.explorer.common.toFormattedSize
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ContentCount
import com.techflyers.compose.file.explorer.usb.UsbOtgManager
import com.techflyers.compose.file.explorer.usb.UsbPartitionVolume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * [ContentHolder] backed by a userspace-mounted USB OTG partition
 * (NTFS via libntfs-3g or FAT12/FAT16/FAT32/exFAT via FatFs).
 */
class UsbFileHolder(
    val volume: UsbPartitionVolume,
    rawPath: String,
    private val cachedIsDir: Boolean? = null,
    private val cachedSize: Long? = null,
    private val cachedLastModified: Long? = null,
    private val cachedIsHidden: Boolean? = null
) : ContentHolder() {

    val usbPath: String = UsbPartitionVolume.normalizeUsbPath(rawPath)
    val isVolumeRoot: Boolean = (usbPath == "/")

    override val uniquePath: String = "usb://${volume.volumeId}$usbPath"

    override val displayName: String = if (isVolumeRoot) {
        volume.displayTitle
    } else {
        usbPath.substringAfterLast('/')
    }

    override val isFolder: Boolean by lazy {
        if (isVolumeRoot) true
        else cachedIsDir ?: (volume.stat(usbPath)?.isDirectory == true)
    }

    override val lastModified: Long by lazy {
        cachedLastModified ?: (volume.stat(usbPath)?.lastModifiedMs ?: 0L)
    }

    override val size: Long by lazy {
        if (isFolder) 0L else cachedSize ?: (volume.stat(usbPath)?.size ?: 0L)
    }

    override val extension: String by lazy {
        if (isFolder) emptyString else displayName.substringAfterLast('.', emptyString).lowercase()
    }

    override val canRead: Boolean
        get() = volume.isMounted

    override val canWrite: Boolean
        get() = volume.isMounted && !volume.isReadOnly

    override val canAddNewContent: Boolean
        get() = isFolder && canWrite

    private var details = emptyString
    private var contentListCount: ContentCount? = null

    override fun isHidden(): Boolean =
        cachedIsHidden ?: displayName.startsWith(".")

    override suspend fun getDetails(): String {
        if (details.isNotEmpty()) return details
        val rightSide = if (lastModified > 0L) {
            lastModified.toFormattedDate()
        } else {
            volume.fileSystemType.displayName
        }

        val leftSide = if (isFolder) {
            if (globalClass.preferencesManager.showFolderContentCount) {
                val count = getContentCount()
                buildString {
                    if (count.folders == 0 && count.files == 0) {
                        append("Ø")
                    } else {
                        if (count.folders > 0) {
                            append("${count.folders} folders")
                            if (count.files > 0) append(" • ")
                        }
                        if (count.files > 0) {
                            append("${count.files} files")
                        }
                    }
                }
            } else {
                volume.fileSystemType.displayName
            }
        } else {
            size.toFormattedSize()
        }

        return (if (leftSide.isNotEmpty()) "$leftSide\t $rightSide" else "\t$rightSide").also {
            details = it
        }
    }

    override suspend fun listContent(): ArrayList<out ContentHolder> = withContext(Dispatchers.IO) {
        if (!volume.isMounted) return@withContext arrayListOf()
        val entries = volume.listDir(usbPath)
        var files = 0
        var folders = 0
        val holders = ArrayList<UsbFileHolder>(entries.size)
        for (entry in entries) {
            if (entry.isDirectory) folders++ else files++
            val childPath = if (usbPath == "/") "/${entry.name}" else "$usbPath/${entry.name}"
            holders.add(
                UsbFileHolder(
                    volume = volume,
                    rawPath = childPath,
                    cachedIsDir = entry.isDirectory,
                    cachedSize = entry.size,
                    cachedLastModified = entry.lastModifiedMs,
                    cachedIsHidden = entry.isHidden
                )
            )
        }
        contentListCount = ContentCount(files, folders)
        holders
    }

    override suspend fun getParent(): ContentHolder? {
        if (isVolumeRoot) return null
        val parentPath = usbPath.substringBeforeLast('/', "").ifEmpty { "/" }
        return UsbFileHolder(
            volume = volume,
            rawPath = parentPath,
            cachedIsDir = true,
            cachedSize = 0L,
            cachedLastModified = 0L
        )
    }

    override suspend fun createSubFile(name: String, onCreated: (ContentHolder?) -> Unit) {
        lastCreationError = null
        if (!canWrite) {
            lastCreationError = if (volume.isReadOnly) {
                "USB volume is mounted read-only"
            } else {
                "USB drive is disconnected"
            }
            onCreated(null)
            return
        }
        val childPath = if (usbPath == "/") "/$name" else "$usbPath/$name"
        val created = withContext(Dispatchers.IO) { volume.createFile(childPath) }
        if (created) {
            onCreated(
                UsbFileHolder(
                    volume = volume,
                    rawPath = childPath,
                    cachedIsDir = false,
                    cachedSize = 0L,
                    cachedLastModified = System.currentTimeMillis()
                )
            )
        } else {
            lastCreationError = "Failed to create file '$name' on USB drive"
            onCreated(null)
        }
    }

    override suspend fun createSubFolder(name: String, onCreated: (ContentHolder?) -> Unit) {
        lastCreationError = null
        if (!canWrite) {
            lastCreationError = if (volume.isReadOnly) {
                "USB volume is mounted read-only"
            } else {
                "USB drive is disconnected"
            }
            onCreated(null)
            return
        }
        val childPath = if (usbPath == "/") "/$name" else "$usbPath/$name"
        val created = withContext(Dispatchers.IO) { volume.mkdir(childPath) }
        if (created) {
            onCreated(
                UsbFileHolder(
                    volume = volume,
                    rawPath = childPath,
                    cachedIsDir = true,
                    cachedSize = 0L,
                    cachedLastModified = System.currentTimeMillis()
                )
            )
        } else {
            lastCreationError = "Failed to create folder '$name' on USB drive"
            onCreated(null)
        }
    }

    override suspend fun getContentCount(): ContentCount = withContext(Dispatchers.IO) {
        contentListCount?.let { return@withContext it }
        if (!volume.isMounted) return@withContext ContentCount(0, 0)
        val entries = volume.listDir(usbPath)
        val folders = entries.count { it.isDirectory }
        val files = entries.size - folders
        ContentCount(files, folders).also { contentListCount = it }
    }

    override suspend fun findFile(name: String): ContentHolder? = withContext(Dispatchers.IO) {
        if (!volume.isMounted) return@withContext null
        val childPath = if (usbPath == "/") "/$name" else "$usbPath/$name"
        val st = volume.stat(childPath) ?: return@withContext null
        if (!st.exists) return@withContext null
        UsbFileHolder(
            volume = volume,
            rawPath = childPath,
            cachedIsDir = st.isDirectory,
            cachedSize = st.size,
            cachedLastModified = st.lastModifiedMs,
            cachedIsHidden = st.isHidden
        )
    }

    override suspend fun isValid(): Boolean = withContext(Dispatchers.IO) {
        val liveVol = UsbOtgManager.getVolume(volume.volumeId) ?: return@withContext false
        if (!liveVol.isMounted) return@withContext false
        if (isVolumeRoot) return@withContext true
        liveVol.stat(usbPath)?.exists == true
    }

    override fun open(
        context: Context,
        anonymous: Boolean,
        skipSupportedExtensions: Boolean,
        customMimeType: String?
    ) {
        if (isFolder) return
        val tab = globalClass.mainActivityManager.getActiveTab() as? FilesTab
        tab?.isLoading = true
        val opener: CoroutineScope = tab?.scope ?: CoroutineScope(Dispatchers.IO)
        opener.launch {
            try {
                val local = copyToCache()
                withContext(Dispatchers.Main) {
                    tab?.isLoading = false
                    local.open(context, anonymous, skipSupportedExtensions, customMimeType)
                }
            } catch (e: Exception) {
                logger.logError(e)
                withContext(Dispatchers.Main) {
                    tab?.isLoading = false
                    showMsg(e.message ?: "Failed to open USB file")
                }
            }
        }
    }

    fun copyToCache(): LocalFileHolder {
        val destDir = File(globalClass.cleanOnExitDir.file, "usb/${volume.volumeId}")
        val rel = usbPath.trimStart('/')
        val dest = File(destDir, rel).canonicalFile
        if (!dest.path.startsWith(destDir.canonicalPath + File.separator)) {
            throw SecurityException("USB path escapes cache folder: $usbPath")
        }
        if (dest.exists() && dest.length() == size && lastModified > 0L && dest.lastModified() == lastModified) {
            return LocalFileHolder(dest)
        }
        volume.copyToLocalFile(usbPath, dest)
        if (lastModified > 0L) {
            runCatching { dest.setLastModified(lastModified) }
        }
        return LocalFileHolder(dest)
    }

    companion object {
        fun rootHolder(volume: UsbPartitionVolume): UsbFileHolder {
            return UsbFileHolder(
                volume = volume,
                rawPath = "/",
                cachedIsDir = true
            )
        }
    }
}
