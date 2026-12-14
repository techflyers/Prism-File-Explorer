package com.techflyers.usbfs

data class UsbVolumeInfo(
    val label: String,
    val fileSystemName: String,
    val totalBytes: Long,
    val freeBytes: Long,
    val isReadOnly: Boolean
)

data class UsbDirEntry(
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModifiedMs: Long,
    val isHidden: Boolean
)

data class UsbStatResult(
    val exists: Boolean,
    val isDirectory: Boolean,
    val size: Long,
    val lastModifiedMs: Long,
    val isHidden: Boolean
)

object UsbFsNative {
    init {
        System.loadLibrary("usbfs")
    }

    @JvmStatic
    external fun nativeMountNtfs(
        blockDevice: UsbBlockDevice,
        sectorSize: Int,
        totalSectors: Long,
        readOnly: Boolean
    ): Long

    @JvmStatic
    external fun nativeMountFat(
        blockDevice: UsbBlockDevice,
        sectorSize: Int,
        totalSectors: Long,
        readOnly: Boolean
    ): Long

    @JvmStatic
    external fun nativeUnmount(handle: Long)

    @JvmStatic
    external fun nativeGetVolumeInfo(handle: Long): UsbVolumeInfo?

    @JvmStatic
    external fun nativeListDir(handle: Long, path: String): ArrayList<UsbDirEntry>?

    @JvmStatic
    external fun nativeStat(handle: Long, path: String): UsbStatResult?

    @JvmStatic
    external fun nativeReadFile(
        handle: Long,
        path: String,
        offset: Long,
        buffer: ByteArray,
        bufOffset: Int,
        length: Int
    ): Int

    @JvmStatic
    external fun nativeWriteFile(
        handle: Long,
        path: String,
        offset: Long,
        buffer: ByteArray,
        bufOffset: Int,
        length: Int
    ): Int

    @JvmStatic
    external fun nativeTruncateFile(handle: Long, path: String, newSize: Long): Int

    @JvmStatic
    external fun nativeCreateFile(handle: Long, path: String): Int

    @JvmStatic
    external fun nativeMkdir(handle: Long, path: String): Int

    @JvmStatic
    external fun nativeDeletePath(handle: Long, path: String): Int

    @JvmStatic
    external fun nativeRenamePath(handle: Long, oldPath: String, newPath: String): Int

    @JvmStatic
    external fun nativeSync(handle: Long): Int
}
