package com.techflyers.usbfs

/**
 * Block-level device abstraction passed from Kotlin to native C filesystems (NTFS-3G / FatFs).
 * Methods are invoked via JNI under the native volume lock.
 */
interface UsbBlockDevice {
    val sectorSize: Int
    val totalSectors: Long

    /**
     * Reads [count] sectors starting at partition-relative [lba] into [buffer] at [offset].
     * Returns 0 on success, or a negative errno value (e.g. -5 for EIO) on failure.
     */
    fun readSectors(lba: Long, count: Int, buffer: ByteArray, offset: Int): Int

    /**
     * Writes [count] sectors starting at partition-relative [lba] from [buffer] at [offset].
     * Returns 0 on success, or a negative errno value on failure.
     */
    fun writeSectors(lba: Long, count: Int, buffer: ByteArray, offset: Int): Int
}
