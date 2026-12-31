package com.techflyers.compose.file.explorer.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.core.content.ContextCompat
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.usbfs.UsbDirEntry
import com.techflyers.usbfs.UsbFsNative
import com.techflyers.usbfs.UsbStatResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

data class PendingUsbDevice(
    val deviceKey: String,
    val device: UsbDevice,
    val displayName: String,
    val needsPermission: Boolean,
    val statusMessage: String? = null
)

class UsbPartitionVolume(
    val volumeId: String,
    val deviceKey: String,
    val nativeHandle: Long,
    val fileSystemType: UsbFileSystemType,
    val label: String,
    val usbProductName: String,
    @Volatile var totalBytes: Long,
    @Volatile var freeBytes: Long,
    val isReadOnly: Boolean,
    val transport: UsbMassStorageTransport,
    val lun: Int,
    val partitionIndex: Int
) {
    private val rwLock = ReentrantReadWriteLock()

    @Volatile
    private var activeHandle: Long = nativeHandle

    @Volatile
    var isMounted: Boolean = true
        internal set

    private inline fun <T> withHandle(defaultValue: T, block: (Long) -> T): T {
        return rwLock.read {
            val h = activeHandle
            if (!isMounted || h == 0L) defaultValue else block(h)
        }
    }

    internal fun unmountSafely() {
        rwLock.write {
            val h = activeHandle
            activeHandle = 0L
            isMounted = false
            if (h != 0L) {
                runCatching { UsbFsNative.nativeSync(h) }
                runCatching { transport.syncCache(lun) }
                runCatching { UsbFsNative.nativeUnmount(h) }
            }
        }
    }

    val displayTitle: String
        get() {
            val base = label.takeIf { it.isNotBlank() }
                ?: usbProductName.takeIf { it.isNotBlank() }
                ?: "USB Drive"
            return if (partitionIndex > 0) "$base (Part ${partitionIndex + 1})" else base
        }

    fun listDir(path: String): List<UsbDirEntry> = withHandle(emptyList()) { h ->
        UsbFsNative.nativeListDir(h, normalizeUsbPath(path)) ?: emptyList()
    }

    fun stat(path: String): UsbStatResult? = withHandle(null) { h ->
        UsbFsNative.nativeStat(h, normalizeUsbPath(path))
    }

    fun exists(path: String): Boolean = stat(path)?.exists == true

    fun createFile(path: String): Boolean {
        if (isReadOnly) return false
        return withHandle(false) { h ->
            UsbFsNative.nativeCreateFile(h, normalizeUsbPath(path)) == 0
        }
    }

    fun mkdir(path: String): Boolean {
        if (isReadOnly) return false
        val norm = normalizeUsbPath(path)
        if (stat(norm)?.let { it.exists && it.isDirectory } == true) return true
        return withHandle(false) { h ->
            UsbFsNative.nativeMkdir(h, norm) == 0
        }
    }

    fun mkdirs(path: String): Boolean {
        if (isReadOnly) return false
        val norm = normalizeUsbPath(path)
        if (norm == "/") return true
        val parts = norm.trim('/').split('/').filter { it.isNotEmpty() }
        var cur = ""
        for (part in parts) {
            cur += "/$part"
            val st = stat(cur)
            if (st?.exists == true) {
                if (!st.isDirectory) return false
            } else {
                val created = withHandle(false) { h -> UsbFsNative.nativeMkdir(h, cur) == 0 }
                if (!created) return false
            }
        }
        return true
    }

    fun deleteRecursive(path: String): Boolean {
        if (isReadOnly) return false
        val norm = normalizeUsbPath(path)
        if (norm == "/") return false
        val st = stat(norm) ?: return false
        if (!st.exists) return true
        if (st.isDirectory) {
            val children = listDir(norm)
            for (child in children) {
                val childPath = if (norm == "/") "/${child.name}" else "$norm/${child.name}"
                if (!deleteRecursive(childPath)) return false
            }
        }
        val rc = withHandle(-1) { h -> UsbFsNative.nativeDeletePath(h, norm) }
        if (rc == 0) refreshSpaceInfo()
        return rc == 0
    }

    fun rename(oldPath: String, newPath: String): Boolean {
        if (isReadOnly) return false
        return withHandle(false) { h ->
            UsbFsNative.nativeRenamePath(
                h,
                normalizeUsbPath(oldPath),
                normalizeUsbPath(newPath)
            ) == 0
        }
    }

    fun openInputStream(path: String): InputStream {
        val norm = normalizeUsbPath(path)
        return object : InputStream() {
            private var offset = 0L
            private var closed = false
            private val oneByte = ByteArray(1)

            override fun read(): Int {
                val n = read(oneByte, 0, 1)
                return if (n == -1) -1 else (oneByte[0].toInt() and 0xFF)
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (closed) throw IOException("Stream closed")
                if (len == 0) return 0
                val chunk = minOf(len, 131072)
                val n = rwLock.read {
                    val h = activeHandle
                    if (!isMounted || h == 0L) throw IOException("USB drive disconnected")
                    UsbFsNative.nativeReadFile(h, norm, offset, b, off, chunk)
                }
                if (n < 0) throw IOException("USB read failed (errno $n)")
                if (n == 0) return -1
                offset += n
                return n
            }

            override fun close() {
                closed = true
            }
        }
    }

    fun writeFromStream(
        path: String,
        input: InputStream,
        overwrite: Boolean = true,
        isAborted: (() -> Boolean)? = null,
        onBytesWritten: ((Long) -> Unit)? = null
    ): Boolean {
        if (!isMounted || isReadOnly) return false
        val norm = normalizeUsbPath(path)
        val existing = stat(norm)
        if (existing?.exists == true) {
            if (!overwrite || existing.isDirectory) return false
            val truncated = withHandle(false) { h -> UsbFsNative.nativeTruncateFile(h, norm, 0L) == 0 }
            if (!truncated) return false
        } else {
            val parent = norm.substringBeforeLast('/', "").ifEmpty { "/" }
            if (parent != "/" && !mkdirs(parent)) return false
            val created = withHandle(false) { h -> UsbFsNative.nativeCreateFile(h, norm) == 0 }
            if (!created) return false
        }

        val buf = ByteArray(131072) // 128 KB chunks
        var offset = 0L
        while (true) {
            if (isAborted?.invoke() == true) {
                runCatching { withHandle(-1) { h -> UsbFsNative.nativeDeletePath(h, norm) } }
                return false
            }
            val read = input.read(buf)
            if (read == -1) break
            if (read == 0) continue
            var writtenInChunk = 0
            while (writtenInChunk < read) {
                val w = rwLock.read {
                    val h = activeHandle
                    if (!isMounted || h == 0L) throw IOException("USB drive disconnected")
                    UsbFsNative.nativeWriteFile(
                        h,
                        norm,
                        offset,
                        buf,
                        writtenInChunk,
                        read - writtenInChunk
                    )
                }
                if (w <= 0) {
                    throw IOException("USB write failed at offset $offset (errno $w)")
                }
                writtenInChunk += w
                offset += w
            }
            onBytesWritten?.invoke(offset)
        }
        sync()
        refreshSpaceInfo()
        return true
    }

    fun copyToLocalFile(
        srcPath: String,
        destFile: File,
        isAborted: (() -> Boolean)? = null,
        onBytesCopied: ((Long) -> Unit)? = null
    ): Boolean {
        destFile.parentFile?.mkdirs()
        openInputStream(srcPath).use { inp ->
            destFile.outputStream().use { out ->
                val buf = ByteArray(131072)
                var total = 0L
                while (true) {
                    if (isAborted?.invoke() == true) return false
                    val n = inp.read(buf)
                    if (n == -1) break
                    out.write(buf, 0, n)
                    total += n
                    onBytesCopied?.invoke(total)
                }
                out.flush()
            }
        }
        return true
    }

    fun sync() {
        withHandle(Unit) { h ->
            runCatching { UsbFsNative.nativeSync(h) }
            runCatching { transport.syncCache(lun) }
        }
    }

    fun refreshSpaceInfo() {
        withHandle(Unit) { h ->
            runCatching {
                val info = UsbFsNative.nativeGetVolumeInfo(h)
                if (info != null) {
                    if (info.totalBytes > 0) totalBytes = info.totalBytes
                    if (info.freeBytes >= 0) freeBytes = info.freeBytes
                }
            }
        }
    }

    companion object {
        fun normalizeUsbPath(path: String): String {
            val trimmed = path.trim().replace('\\', '/')
            if (trimmed.isEmpty() || trimmed == "/") return "/"
            val withLeading = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
            return withLeading.trimEnd('/').ifEmpty { "/" }
        }
    }
}

object UsbOtgManager {
    private const val ACTION_USB_PERMISSION =
        "com.techflyers.compose.file.explorer.action.USB_PERMISSION"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mountMutex = Mutex()

    private val mountedVolumes = ConcurrentHashMap<String, UsbPartitionVolume>()
    private val activeTransports = ConcurrentHashMap<String, UsbMassStorageTransport>()
    private val pendingDevices = ConcurrentHashMap<String, PendingUsbDevice>()
    private val forcedDirectDeviceKeys = ConcurrentHashMap.newKeySet<String>()
    private val declinedPermissionKeys = ConcurrentHashMap.newKeySet<String>()
    private val ejectedDeviceKeys = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var receiverRegistered = false

    @Volatile
    private var pendingOpenAfterMountDeviceKey: String? = null

    @Volatile
    private var onVolumeMountedOpenCallback: ((UsbPartitionVolume) -> Unit)? = null

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = getUsbDeviceExtra(intent)
                    if (device != null && UsbMassStorageTransport.findMassStorageInterface(device) != null) {
                        val key = deviceKey(device)
                        declinedPermissionKeys.remove(key)
                        ejectedDeviceKeys.remove(key)
                        scope.launch {
                            // Give Android vold a brief window to mount FAT32/exFAT natively first
                            delay(1200L)
                            scanAndMountIfNeeded(context.applicationContext, allowPermissionPrompt = false)
                            globalClass.mainActivityManager.updateStorageDevices()
                        }
                    }
                }

                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = getUsbDeviceExtra(intent)
                    if (device != null) {
                        val key = deviceKey(device)
                        declinedPermissionKeys.remove(key)
                        forcedDirectDeviceKeys.remove(key)
                        ejectedDeviceKeys.remove(key)
                        scope.launch {
                            unmountDeviceByKey(key)
                            globalClass.mainActivityManager.updateStorageDevices()
                        }
                    }
                }

                ACTION_USB_PERMISSION -> {
                    val device = getUsbDeviceExtra(intent) ?: return
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val key = deviceKey(device)
                    if (granted) {
                        declinedPermissionKeys.remove(key)
                        scope.launch {
                            val volumes = mountDevice(context.applicationContext, device)
                            globalClass.mainActivityManager.updateStorageDevices()
                            if (volumes.isNotEmpty() && pendingOpenAfterMountDeviceKey == key) {
                                pendingOpenAfterMountDeviceKey = null
                                val cb = onVolumeMountedOpenCallback
                                onVolumeMountedOpenCallback = null
                                cb?.invoke(volumes.first())
                            } else if (volumes.isEmpty()) {
                                globalClass.showMsg("No supported NTFS, exFAT, or FAT partitions found on USB drive")
                            }
                        }
                    } else {
                        declinedPermissionKeys.add(key)
                        if (pendingOpenAfterMountDeviceKey == key) {
                            pendingOpenAfterMountDeviceKey = null
                            onVolumeMountedOpenCallback = null
                        }
                        pendingDevices[key] = PendingUsbDevice(
                            deviceKey = key,
                            device = device,
                            displayName = buildUsbDeviceName(device),
                            needsPermission = true,
                            statusMessage = "USB permission required — tap to grant access"
                        )
                        globalClass.mainActivityManager.refreshStorageDevices(force = true)
                    }
                }

                Intent.ACTION_MEDIA_MOUNTED,
                Intent.ACTION_MEDIA_UNMOUNTED,
                Intent.ACTION_MEDIA_EJECT,
                Intent.ACTION_MEDIA_BAD_REMOVAL,
                Intent.ACTION_MEDIA_REMOVED,
                Intent.ACTION_MEDIA_UNMOUNTABLE -> {
                    scope.launch {
                        scanAndMountIfNeeded(context.applicationContext, allowPermissionPrompt = false)
                        globalClass.mainActivityManager.updateStorageDevices()
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun getUsbDeviceExtra(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }

    fun ensureInitialized(context: Context) {
        if (receiverRegistered) return
        synchronized(this) {
            if (receiverRegistered) return
            try {
                val appCtx = context.applicationContext
                val usbFilter = IntentFilter().apply {
                    addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                    addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
                    addAction(ACTION_USB_PERMISSION)
                }
                ContextCompat.registerReceiver(
                    appCtx,
                    usbReceiver,
                    usbFilter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )

                val mediaFilter = IntentFilter().apply {
                    addAction(Intent.ACTION_MEDIA_MOUNTED)
                    addAction(Intent.ACTION_MEDIA_UNMOUNTED)
                    addAction(Intent.ACTION_MEDIA_EJECT)
                    addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
                    addAction(Intent.ACTION_MEDIA_REMOVED)
                    addAction(Intent.ACTION_MEDIA_UNMOUNTABLE)
                    addDataScheme("file")
                }
                ContextCompat.registerReceiver(
                    appCtx,
                    usbReceiver,
                    mediaFilter,
                    ContextCompat.RECEIVER_EXPORTED
                )
                receiverRegistered = true
                logger.recordBreadcrumb("UsbOtg", "receivers registered")
            } catch (t: Throwable) {
                logger.logError(t)
                logger.recordBreadcrumb("UsbOtg", "ensureInitialized failed: ${t::class.java.simpleName}: ${t.message}")
            }
        }
    }

    fun deviceKey(device: UsbDevice): String =
        "${device.vendorId}:${device.productId}:${device.deviceId}"

    fun buildUsbDeviceName(device: UsbDevice): String {
        val mfg = device.manufacturerName?.trim().orEmpty()
        val prod = device.productName?.trim().orEmpty()
        return when {
            prod.isNotEmpty() && mfg.isNotEmpty() && !prod.startsWith(mfg, ignoreCase = true) -> "$mfg $prod"
            prod.isNotEmpty() -> prod
            mfg.isNotEmpty() -> "$mfg USB Drive"
            else -> "USB Drive (${device.vendorId.toString(16)}:${device.productId.toString(16)})"
        }
    }

    fun getMountedVolumes(): List<UsbPartitionVolume> = mountedVolumes.values.toList()

    fun getVolume(volumeId: String): UsbPartitionVolume? = mountedVolumes[volumeId]

    fun getPendingDevices(): List<PendingUsbDevice> = pendingDevices.values.toList()

    /**
     * Checks whether [volume] from Android's [StorageManager] represents a USB OTG drive
     * rather than a built-in microSD card slot.
     */
    fun isOsVolumeUsb(context: Context, volume: StorageVolume, mountDir: File): Boolean {
        val desc = runCatching { volume.getDescription(context) }.getOrNull().orEmpty()
        if (desc.contains("usb", ignoreCase = true) ||
            desc.contains("otg", ignoreCase = true) ||
            desc.contains("flash", ignoreCase = true) ||
            desc.contains("mass storage", ignoreCase = true)
        ) {
            return true
        }
        val path = mountDir.absolutePath.lowercase()
        if (path.contains("usb") || path.contains("otg")) return true

        // Check if any USB mass storage device is attached whose name matches the volume description
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        val usbDevices = usbManager.deviceList.values.filter {
            UsbMassStorageTransport.findMassStorageInterface(it) != null
        }
        if (usbDevices.isEmpty()) return false
        if (desc.contains("sd card", ignoreCase = true) || desc.contains("sdcard", ignoreCase = true)) {
            return false
        }
        return usbDevices.any { dev ->
            val prod = dev.productName.orEmpty()
            val mfg = dev.manufacturerName.orEmpty()
            (prod.isNotBlank() && desc.contains(prod, ignoreCase = true)) ||
                (mfg.isNotBlank() && desc.contains(mfg, ignoreCase = true))
        }
    }

    private fun findMountedOsUsbDescriptions(context: Context): List<String> {
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager ?: return emptyList()
        val descs = mutableListOf<String>()
        for (sv in sm.storageVolumes) {
            if (sv.isPrimary || !sv.isRemovable) continue
            if (sv.state != Environment.MEDIA_MOUNTED) continue
            val dir = resolveStorageVolumeDir(sv) ?: continue
            if (!dir.exists() || !dir.canRead()) continue
            if (isOsVolumeUsb(context, sv, dir)) {
                descs.add(runCatching { sv.getDescription(context) }.getOrNull().orEmpty())
            }
        }
        return descs
    }

    private fun isDeviceMountedByOs(
        device: UsbDevice,
        attachedCount: Int,
        osUsbDescriptions: List<String>
    ): Boolean {
        if (osUsbDescriptions.isEmpty()) return false
        val prod = device.productName?.trim().orEmpty()
        val mfg = device.manufacturerName?.trim().orEmpty()
        if (prod.isNotBlank() || mfg.isNotBlank()) {
            return osUsbDescriptions.any { desc ->
                (prod.isNotBlank() && desc.contains(prod, ignoreCase = true)) ||
                    (mfg.isNotBlank() && desc.contains(mfg, ignoreCase = true))
            }
        }
        return attachedCount == 1
    }

    private fun resolveStorageVolumeDir(sv: StorageVolume): File? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            sv.directory?.let { return it }
        }
        val uuid = sv.uuid
        if (!uuid.isNullOrBlank()) {
            val f = File("/storage/$uuid")
            if (f.exists()) return f
        }
        return runCatching {
            val m = StorageVolume::class.java.getMethod("getPathFile")
            m.invoke(sv) as? File
        }.getOrNull()
    }

    /**
     * Scans connected USB Mass Storage devices, cleans up detached ones, and mounts
     * any unmounted USB drives for which permission is already granted.
     */
    suspend fun scanAndMountIfNeeded(
        context: Context,
        allowPermissionPrompt: Boolean = false
    ) {
        ensureInitialized(context)
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return

        mountMutex.withLock {
            val attached = usbManager.deviceList.values
                .filter { UsbMassStorageTransport.findMassStorageInterface(it) != null }
            val attachedKeys = attached.map { deviceKey(it) }.toSet()

            // Unmount any volumes whose USB device is no longer attached
            val staleKeys = activeTransports.keys.filter { it !in attachedKeys }
            for (k in staleKeys) {
                unmountDeviceLocked(k)
            }
            pendingDevices.keys.filter { it !in attachedKeys }.forEach { pendingDevices.remove(it) }
            ejectedDeviceKeys.retainAll(attachedKeys)

            val osUsbDescriptions = findMountedOsUsbDescriptions(context)

            for (device in attached) {
                val key = deviceKey(device)
                if (activeTransports.containsKey(key)) {
                    pendingDevices.remove(key)
                    continue
                }

                if (key in ejectedDeviceKeys) {
                    pendingDevices[key] = PendingUsbDevice(
                        deviceKey = key,
                        device = device,
                        displayName = buildUsbDeviceName(device),
                        needsPermission = !usbManager.hasPermission(device),
                        statusMessage = "Ejected — tap to remount"
                    )
                    continue
                }

                // If Android OS already mounted this USB drive (and user didn't force direct driver),
                // don't claimInterface(force=true) which would kick the kernel driver off.
                if (isDeviceMountedByOs(device, attached.size, osUsbDescriptions) && key !in forcedDirectDeviceKeys) {
                    pendingDevices.remove(key)
                    continue
                }

                if (usbManager.hasPermission(device)) {
                    val mounted = mountDeviceLocked(context, usbManager, device)
                    if (mounted.isEmpty() && !pendingDevices.containsKey(key)) {
                        pendingDevices[key] = PendingUsbDevice(
                            deviceKey = key,
                            device = device,
                            displayName = buildUsbDeviceName(device),
                            needsPermission = false,
                            statusMessage = "Unsupported or empty partition table"
                        )
                    }
                } else {
                    pendingDevices[key] = PendingUsbDevice(
                        deviceKey = key,
                        device = device,
                        displayName = buildUsbDeviceName(device),
                        needsPermission = true,
                        statusMessage = "Tap to mount USB drive (NTFS / exFAT / FAT32)"
                    )
                    if (allowPermissionPrompt && key !in declinedPermissionKeys) {
                        requestPermissionInternal(context, usbManager, device)
                    }
                }
            }
        }
    }

    fun requestPermissionAndMount(
        context: Context,
        device: UsbDevice,
        forceDirect: Boolean = false,
        onMounted: ((UsbPartitionVolume) -> Unit)? = null
    ) {
        ensureInitialized(context)
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return
        val key = deviceKey(device)
        ejectedDeviceKeys.remove(key)
        if (forceDirect) {
            forcedDirectDeviceKeys.add(key)
        }
        pendingOpenAfterMountDeviceKey = key
        onVolumeMountedOpenCallback = onMounted

        if (usbManager.hasPermission(device)) {
            scope.launch {
                val volumes = mountDevice(context.applicationContext, device)
                globalClass.mainActivityManager.updateStorageDevices()
                if (volumes.isNotEmpty() && pendingOpenAfterMountDeviceKey == key) {
                    pendingOpenAfterMountDeviceKey = null
                    val cb = onVolumeMountedOpenCallback
                    onVolumeMountedOpenCallback = null
                    cb?.invoke(volumes.first())
                } else if (volumes.isEmpty()) {
                    globalClass.showMsg("Could not mount USB drive (no supported partitions found)")
                }
            }
        } else {
            requestPermissionInternal(context, usbManager, device)
        }
    }

    private fun requestPermissionInternal(
        context: Context,
        usbManager: UsbManager,
        device: UsbDevice
    ) {
        val intent = Intent(ACTION_USB_PERMISSION).apply {
            setPackage(context.packageName)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getBroadcast(context, device.deviceId, intent, flags)
        usbManager.requestPermission(device, pi)
    }

    suspend fun mountDevice(context: Context, device: UsbDevice): List<UsbPartitionVolume> {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return emptyList()
        return mountMutex.withLock {
            mountDeviceLocked(context, usbManager, device)
        }
    }

    private fun mountDeviceLocked(
        context: Context,
        usbManager: UsbManager,
        device: UsbDevice
    ): List<UsbPartitionVolume> {
        val key = deviceKey(device)
        val existing = mountedVolumes.values.filter { it.deviceKey == key }
        if (existing.isNotEmpty()) return existing

        val transport = UsbMassStorageTransport.open(usbManager, device) ?: return emptyList()
        val result = mutableListOf<UsbPartitionVolume>()
        val unsupportedNames = mutableListOf<String>()

        try {
            val maxLun = transport.maxLun.coerceIn(0, 7)
            for (lun in 0..maxLun) {
                val cap = transport.initLun(lun) ?: continue
                val sectorBuf = ByteArray(cap.blockSize)
                val partitions = PartitionTableParser.parsePartitions(
                    totalSectors = cap.totalBlocks,
                    sectorSize = cap.blockSize
                ) { lba ->
                    val rc = transport.readSectorsWithBlockSize(
                        lun, lba, 1, cap.blockSize, sectorBuf, 0
                    )
                    if (rc == 0) sectorBuf.copyOf() else null
                }

                val productName = listOf(cap.vendor, cap.product)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                    .ifEmpty { buildUsbDeviceName(device) }

                for (part in partitions) {
                    if (!part.fileSystemType.isSupported) {
                        unsupportedNames.add(part.fileSystemType.displayName)
                        continue
                    }
                    val blockDev = UsbBlockDeviceAdapter(
                        transport = transport,
                        lun = lun,
                        partitionStartLba = part.startLba,
                        totalSectors = part.sectorCount,
                        sectorSize = cap.blockSize
                    )
                    val handle = when (part.fileSystemType) {
                        UsbFileSystemType.NTFS -> UsbFsNative.nativeMountNtfs(
                            blockDevice = blockDev,
                            sectorSize = cap.blockSize,
                            totalSectors = part.sectorCount,
                            readOnly = cap.isWriteProtected
                        )
                        UsbFileSystemType.EXFAT,
                        UsbFileSystemType.FAT32,
                        UsbFileSystemType.FAT16,
                        UsbFileSystemType.FAT12 -> UsbFsNative.nativeMountFat(
                            blockDevice = blockDev,
                            sectorSize = cap.blockSize,
                            totalSectors = part.sectorCount,
                            readOnly = cap.isWriteProtected
                        )
                        else -> 0L
                    }

                    if (handle != 0L) {
                        val info = UsbFsNative.nativeGetVolumeInfo(handle)
                        val volId = "usb_${device.vendorId}_${device.productId}_${device.deviceId}_l${lun}_p${part.index}"
                        val label = info?.label?.takeIf { it.isNotBlank() }
                            ?: part.label.takeIf { it.isNotBlank() }
                            ?: ""
                        val totalBytes = info?.totalBytes?.takeIf { it > 0 }
                            ?: (part.sectorCount * cap.blockSize.toLong())
                        val freeBytes = info?.freeBytes?.coerceAtLeast(0L) ?: 0L
                        val readOnly = info?.isReadOnly ?: cap.isWriteProtected

                        val vol = UsbPartitionVolume(
                            volumeId = volId,
                            deviceKey = key,
                            nativeHandle = handle,
                            fileSystemType = part.fileSystemType,
                            label = label,
                            usbProductName = productName,
                            totalBytes = totalBytes,
                            freeBytes = freeBytes,
                            isReadOnly = readOnly,
                            transport = transport,
                            lun = lun,
                            partitionIndex = part.index
                        )
                        mountedVolumes[volId] = vol
                        result.add(vol)
                    }
                }
            }

            if (result.isNotEmpty()) {
                activeTransports[key] = transport
                pendingDevices.remove(key)
            } else {
                transport.close()
                val msg = if (unsupportedNames.isNotEmpty()) {
                    "Unsupported filesystem: ${unsupportedNames.distinct().joinToString(", ")}"
                } else {
                    "No readable NTFS, exFAT, or FAT partitions found"
                }
                pendingDevices[key] = PendingUsbDevice(
                    deviceKey = key,
                    device = device,
                    displayName = buildUsbDeviceName(device),
                    needsPermission = false,
                    statusMessage = msg
                )
            }
        } catch (e: Exception) {
            logger.logError(e)
            transport.close()
        }
        return result
    }

    suspend fun unmountDeviceByKey(deviceKey: String) {
        mountMutex.withLock {
            unmountDeviceLocked(deviceKey)
        }
    }

    suspend fun ejectVolume(volumeId: String): Boolean {
        val vol = mountedVolumes[volumeId] ?: return false
        ejectedDeviceKeys.add(vol.deviceKey)
        unmountDeviceByKey(vol.deviceKey)
        globalClass.mainActivityManager.updateStorageDevices()
        return true
    }

    private fun unmountDeviceLocked(deviceKey: String) {
        val toRemove = mountedVolumes.values.filter { it.deviceKey == deviceKey }
        for (vol in toRemove) {
            mountedVolumes.remove(vol.volumeId)
            vol.unmountSafely()
        }
        activeTransports.remove(deviceKey)?.close()
    }
}
