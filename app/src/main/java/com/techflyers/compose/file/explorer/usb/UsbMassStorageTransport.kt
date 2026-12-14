package com.techflyers.compose.file.explorer.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/**
 * USB Mass Storage Class (Bulk-Only Transport / SCSI Transparent Command Set) driver
 * communicating directly through Android's [UsbDeviceConnection] without root.
 */
class UsbMassStorageTransport private constructor(
    val device: UsbDevice,
    private val usbInterface: UsbInterface,
    private val connection: UsbDeviceConnection,
    private val bulkIn: UsbEndpoint,
    private val bulkOut: UsbEndpoint
) {
    private val lock = Any()
    private val tagGenerator = AtomicInteger(1)
    private val maxBulkChunkBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) 65536 else 16384
    private val transferTimeoutMs = 15_000

    @Volatile
    var isClosed: Boolean = false
        private set

    val maxLun: Int by lazy { queryMaxLun() }

    data class LunCapacity(
        val lun: Int,
        val blockSize: Int,
        val totalBlocks: Long,
        val vendor: String,
        val product: String,
        val isWriteProtected: Boolean
    )

    companion object {
        private const val SUBCLASS_SCSI = 0x06
        private const val SUBCLASS_SFF8070I = 0x05
        private const val SUBCLASS_ATAPI = 0x02
        private const val PROTOCOL_BOT = 0x50

        private const val CBW_SIGNATURE = 0x43425355
        private const val CSW_SIGNATURE = 0x53425355
        private const val CBW_SIZE = 31
        private const val CSW_SIZE = 13

        private const val REQ_BULK_ONLY_RESET = 0xFF
        private const val REQ_GET_MAX_LUN = 0xFE

        fun findMassStorageInterface(device: UsbDevice): Triple<UsbInterface, UsbEndpoint, UsbEndpoint>? {
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                val validSubclass = intf.interfaceSubclass == SUBCLASS_SCSI ||
                    intf.interfaceSubclass == SUBCLASS_SFF8070I ||
                    intf.interfaceSubclass == SUBCLASS_ATAPI
                if (intf.interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE &&
                    validSubclass &&
                    intf.interfaceProtocol == PROTOCOL_BOT
                ) {
                    var epIn: UsbEndpoint? = null
                    var epOut: UsbEndpoint? = null
                    for (e in 0 until intf.endpointCount) {
                        val ep = intf.getEndpoint(e)
                        if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                            if (ep.direction == UsbConstants.USB_DIR_IN && epIn == null) {
                                epIn = ep
                            } else if (ep.direction == UsbConstants.USB_DIR_OUT && epOut == null) {
                                epOut = ep
                            }
                        }
                    }
                    if (epIn != null && epOut != null) {
                        return Triple(intf, epIn, epOut)
                    }
                }
            }
            return null
        }

        fun open(usbManager: UsbManager, device: UsbDevice): UsbMassStorageTransport? {
            val (intf, epIn, epOut) = findMassStorageInterface(device) ?: return null
            val conn = usbManager.openDevice(device) ?: return null
            if (!conn.claimInterface(intf, true)) {
                conn.close()
                return null
            }
            return UsbMassStorageTransport(device, intf, conn, epIn, epOut)
        }
    }

    private fun queryMaxLun(): Int {
        synchronized(lock) {
            if (isClosed) return 0
            val buf = ByteArray(1)
            val rc = connection.controlTransfer(
                0xA1, // Device-to-host, Class, Interface
                REQ_GET_MAX_LUN,
                0,
                usbInterface.id,
                buf,
                1,
                2000
            )
            return if (rc == 1) (buf[0].toInt() and 0x0F) else 0
        }
    }

    private fun bulkOnlyReset() {
        connection.controlTransfer(
            0x21, // Host-to-device, Class, Interface
            REQ_BULK_ONLY_RESET,
            0,
            usbInterface.id,
            null,
            0,
            3000
        )
        clearEndpointHalt(bulkIn)
        clearEndpointHalt(bulkOut)
    }

    private fun clearEndpointHalt(ep: UsbEndpoint) {
        connection.controlTransfer(
            0x02, // Host-to-device, Standard, Endpoint
            0x01, // CLEAR_FEATURE
            0x00, // ENDPOINT_HALT
            ep.address,
            null,
            0,
            2000
        )
    }

    private fun buildCbw(
        tag: Int,
        transferLen: Int,
        directionIn: Boolean,
        lun: Int,
        cdb: ByteArray
    ): ByteArray {
        val cbw = ByteArray(CBW_SIZE)
        val bb = ByteBuffer.wrap(cbw).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(CBW_SIGNATURE)
        bb.putInt(tag)
        bb.putInt(transferLen)
        bb.put(if (directionIn && transferLen > 0) 0x80.toByte() else 0x00.toByte())
        bb.put((lun and 0x0F).toByte())
        bb.put((cdb.size and 0x1F).toByte())
        System.arraycopy(cdb, 0, cbw, 15, minOf(cdb.size, 16))
        return cbw
    }

    /**
     * Executes a single SCSI command via Bulk-Only Transport.
     * Returns CSW status (0 = pass, 1 = command failed, 2 = phase error, -1 = transport error).
     */
    private fun executeScsiCommand(
        lun: Int,
        cdb: ByteArray,
        dataBuffer: ByteArray?,
        dataOffset: Int,
        dataLength: Int,
        directionIn: Boolean,
        requireFullTransfer: Boolean = false
    ): Int {
        if (isClosed) return -1
        val tag = tagGenerator.getAndIncrement()
        val cbw = buildCbw(tag, dataLength, directionIn, lun, cdb)

        var cbwSent = connection.bulkTransfer(bulkOut, cbw, CBW_SIZE, transferTimeoutMs)
        if (cbwSent != CBW_SIZE) {
            bulkOnlyReset()
            cbwSent = connection.bulkTransfer(bulkOut, cbw, CBW_SIZE, transferTimeoutMs)
            if (cbwSent != CBW_SIZE) return -1
        }

        var transferred = 0
        if (dataLength > 0 && dataBuffer != null) {
            val ep = if (directionIn) bulkIn else bulkOut
            while (transferred < dataLength) {
                val chunk = minOf(maxBulkChunkBytes, dataLength - transferred)
                val rc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
                    connection.bulkTransfer(ep, dataBuffer, dataOffset + transferred, chunk, transferTimeoutMs)
                } else {
                    val tmp = ByteArray(chunk)
                    if (!directionIn) System.arraycopy(dataBuffer, dataOffset + transferred, tmp, 0, chunk)
                    val r = connection.bulkTransfer(ep, tmp, chunk, transferTimeoutMs)
                    if (directionIn && r > 0) System.arraycopy(tmp, 0, dataBuffer, dataOffset + transferred, r)
                    r
                }
                if (rc < 0) {
                    // Stall or bus error during data phase -> clear halt and read CSW
                    clearEndpointHalt(ep)
                    break
                }
                if (rc == 0) break
                transferred += rc
                if (rc < chunk) break
            }
        }

        val csw = ByteArray(CSW_SIZE)
        var cswRead = connection.bulkTransfer(bulkIn, csw, CSW_SIZE, transferTimeoutMs)
        if (cswRead < 0) {
            clearEndpointHalt(bulkIn)
            cswRead = connection.bulkTransfer(bulkIn, csw, CSW_SIZE, transferTimeoutMs)
        }
        if (cswRead != CSW_SIZE) {
            bulkOnlyReset()
            return -1
        }

        val bb = ByteBuffer.wrap(csw).order(ByteOrder.LITTLE_ENDIAN)
        val sig = bb.int
        val respTag = bb.int
        val residue = bb.int
        val status = bb.get().toInt() and 0xFF

        if (sig != CSW_SIGNATURE || respTag != tag || status == 2) {
            bulkOnlyReset()
            return 2
        }
        if (status == 0 && dataLength > 0 && dataBuffer != null) {
            val expectedValid = (dataLength.toLong() - (residue.toLong() and 0xFFFFFFFFL)).coerceAtLeast(0L)
            if (requireFullTransfer && (residue != 0 || transferred < dataLength)) {
                return -1
            }
            if (transferred < expectedValid) {
                return -1
            }
        }
        return status
    }

    private fun requestSense(lun: Int): ByteArray? {
        val cdb = byteArrayOf(0x03, 0, 0, 0, 18, 0)
        val sense = ByteArray(18)
        val status = executeScsiCommand(lun, cdb, sense, 0, sense.size, directionIn = true)
        return if (status == 0) sense else null
    }

    private fun executeWithSenseRetry(
        lun: Int,
        cdb: ByteArray,
        dataBuffer: ByteArray?,
        dataOffset: Int,
        dataLength: Int,
        directionIn: Boolean,
        requireFullTransfer: Boolean = false
    ): Int {
        synchronized(lock) {
            for (attempt in 0 until 5) {
                if (isClosed) return -1
                val status = executeScsiCommand(lun, cdb, dataBuffer, dataOffset, dataLength, directionIn, requireFullTransfer)
                if (status == 0) return 0
                if (status == 1) {
                    val sense = requestSense(lun)
                    val senseKey = sense?.getOrNull(2)?.toInt()?.and(0x0F) ?: -1
                    val asc = sense?.getOrNull(12)?.toInt()?.and(0xFF) ?: 0
                    if (senseKey == 0x06 || (senseKey == 0x02 && asc == 0x04)) {
                        // Unit Attention or Logical Unit Becoming Ready -> retry
                        Thread.sleep(100L * (attempt + 1))
                        continue
                    }
                    if (senseKey == 0x07) {
                        return -30 // EROFS (Data Protect / write protected)
                    }
                    return -5 // EIO
                }
                if (attempt < 2) {
                    Thread.sleep(80L)
                    continue
                }
                return -5
            }
            return -5
        }
    }

    fun initLun(lun: Int): LunCapacity? {
        // 1. TEST UNIT READY (with Unit Attention / Not Ready retry)
        val turCdb = byteArrayOf(0x00, 0, 0, 0, 0, 0)
        var ready = false
        for (i in 0 until 8) {
            val rc = executeWithSenseRetry(lun, turCdb, null, 0, 0, directionIn = true)
            if (rc == 0) {
                ready = true
                break
            }
            Thread.sleep(150L)
        }
        if (!ready) return null

        // 2. INQUIRY
        var vendor = ""
        var product = ""
        val inqCdb = byteArrayOf(0x12, 0, 0, 0, 36, 0)
        val inqBuf = ByteArray(36)
        if (executeWithSenseRetry(lun, inqCdb, inqBuf, 0, 36, directionIn = true) == 0) {
            vendor = String(inqBuf, 8, 8, Charsets.US_ASCII).trim()
            product = String(inqBuf, 16, 16, Charsets.US_ASCII).trim()
        }

        // 3. MODE SENSE (6) to detect hardware write-protect flag (byte 2 bit 7)
        var writeProtected = false
        val modeCdb = byteArrayOf(0x1A, 0, 0x3F, 0, 4, 0)
        val modeBuf = ByteArray(4)
        if (executeWithSenseRetry(lun, modeCdb, modeBuf, 0, 4, directionIn = true) == 0) {
            writeProtected = (modeBuf[2].toInt() and 0x80) != 0
        }

        // 4. READ CAPACITY (10), fallback to READ CAPACITY (16) for >2TB
        val cap10Cdb = byteArrayOf(0x25, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        val cap10Buf = ByteArray(8)
        if (executeWithSenseRetry(lun, cap10Cdb, cap10Buf, 0, 8, directionIn = true) != 0) {
            return null
        }
        val bb10 = ByteBuffer.wrap(cap10Buf).order(ByteOrder.BIG_ENDIAN)
        val lastLba32 = bb10.int.toLong() and 0xFFFFFFFFL
        var blockSize = bb10.int
        var totalBlocks = lastLba32 + 1L

        if (lastLba32 == 0xFFFFFFFFL) {
            val cap16Cdb = ByteArray(16)
            cap16Cdb[0] = 0x9E.toByte()
            cap16Cdb[1] = 0x10
            cap16Cdb[13] = 32
            val cap16Buf = ByteArray(32)
            if (executeWithSenseRetry(lun, cap16Cdb, cap16Buf, 0, 32, directionIn = true) == 0) {
                val bb16 = ByteBuffer.wrap(cap16Buf).order(ByteOrder.BIG_ENDIAN)
                totalBlocks = bb16.long + 1L
                blockSize = bb16.int
            }
        }

        if (blockSize <= 0 || blockSize > 4096 || totalBlocks <= 0L) return null
        return LunCapacity(
            lun = lun,
            blockSize = blockSize,
            totalBlocks = totalBlocks,
            vendor = vendor,
            product = product,
            isWriteProtected = writeProtected
        )
    }

    fun readSectorsWithBlockSize(
        lun: Int,
        lba: Long,
        count: Int,
        blockSize: Int,
        buffer: ByteArray,
        offset: Int
    ): Int {
        if (isClosed) return -19
        if (count <= 0) return 0
        val use16 = lba > 0xFFFFFFFFL || count > 0xFFFF
        val cdb = if (use16) {
            ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN).apply {
                put(0x88.toByte())
                put(0)
                putLong(lba)
                putInt(count)
                put(0)
                put(0)
            }.array()
        } else {
            ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN).apply {
                put(0x28.toByte())
                put(0)
                putInt(lba.toInt())
                put(0)
                putShort(count.toShort())
                put(0)
            }.array()
        }
        return executeWithSenseRetry(
            lun, cdb, buffer, offset, count * blockSize, directionIn = true, requireFullTransfer = true
        )
    }

    fun writeSectorsWithBlockSize(
        lun: Int,
        lba: Long,
        count: Int,
        blockSize: Int,
        buffer: ByteArray,
        offset: Int
    ): Int {
        if (isClosed) return -19
        if (count <= 0) return 0
        val use16 = lba > 0xFFFFFFFFL || count > 0xFFFF
        val cdb = if (use16) {
            ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN).apply {
                put(0x8A.toByte()) // WRITE (16)
                put(0)
                putLong(lba)
                putInt(count)
                put(0)
                put(0)
            }.array()
        } else {
            ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN).apply {
                put(0x2A.toByte()) // WRITE (10)
                put(0)
                putInt(lba.toInt())
                put(0)
                putShort(count.toShort())
                put(0)
            }.array()
        }
        return executeWithSenseRetry(
            lun, cdb, buffer, offset, count * blockSize, directionIn = false, requireFullTransfer = true
        )
    }

    fun syncCache(lun: Int): Boolean {
        if (isClosed) return false
        val cdb = byteArrayOf(0x35, 0, 0, 0, 0, 0, 0, 0, 0, 0) // SYNCHRONIZE CACHE (10)
        return executeWithSenseRetry(lun, cdb, null, 0, 0, directionIn = true) == 0
    }

    fun close() {
        synchronized(lock) {
            if (isClosed) return
            isClosed = true
            runCatching { connection.releaseInterface(usbInterface) }
            runCatching { connection.close() }
        }
    }
}
