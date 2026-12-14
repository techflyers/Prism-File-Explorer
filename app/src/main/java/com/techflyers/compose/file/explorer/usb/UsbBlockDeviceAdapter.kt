package com.techflyers.compose.file.explorer.usb

import com.techflyers.usbfs.UsbBlockDevice

/**
 * Exposes a single partition on a [UsbMassStorageTransport] LUN as a partition-relative [UsbBlockDevice].
 */
class UsbBlockDeviceAdapter(
    private val transport: UsbMassStorageTransport,
    private val lun: Int,
    private val partitionStartLba: Long,
    override val totalSectors: Long,
    override val sectorSize: Int
) : UsbBlockDevice {

    override fun readSectors(lba: Long, count: Int, buffer: ByteArray, offset: Int): Int {
        if (lba < 0L || count <= 0 || lba + count > totalSectors) return -22 // EINVAL
        return transport.readSectorsWithBlockSize(
            lun = lun,
            lba = partitionStartLba + lba,
            count = count,
            blockSize = sectorSize,
            buffer = buffer,
            offset = offset
        )
    }

    override fun writeSectors(lba: Long, count: Int, buffer: ByteArray, offset: Int): Int {
        if (lba < 0L || count <= 0 || lba + count > totalSectors) return -22 // EINVAL
        return transport.writeSectorsWithBlockSize(
            lun = lun,
            lba = partitionStartLba + lba,
            count = count,
            blockSize = sectorSize,
            buffer = buffer,
            offset = offset
        )
    }
}
