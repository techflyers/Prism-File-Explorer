package com.techflyers.compose.file.explorer.coil.remote

import com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.RemoteRandomAccess
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class BufferedRandomAccessReaderTest {

    private class FakeRemoteRandomAccess(
        private val payload: ByteArray
    ) : RemoteRandomAccess {
        var readCalls = 0
        var totalBytesTransferred = 0L
        var closed = false

        override val size: Long get() = payload.size.toLong()

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            readCalls++
            if (position < 0L || position >= payload.size) return -1
            val avail = minOf(length, payload.size - position.toInt())
            System.arraycopy(payload, position.toInt(), buffer, offset, avail)
            totalBytesTransferred += avail
            return avail
        }

        override fun close() {
            closed = true
        }
    }

    @Test
    fun cachesAlignedChunksAndReusesThem() {
        val data = ByteArray(10_000) { (it % 251).toByte() }
        val fake = FakeRemoteRandomAccess(data)
        val reader = BufferedRandomAccessReader(
            source = fake,
            chunkSize = 1024,
            maxCachedChunks = 4,
            maxNetworkBytes = 64 * 1024
        )

        val buf1 = ByteArray(100)
        assertEquals(100, reader.readAt(10, buf1, 0, 100))
        assertArrayEquals(data.copyOfRange(10, 110), buf1)
        assertEquals(1, fake.readCalls)

        // Second read inside the same 1024-byte chunk should hit cache without network I/O.
        val buf2 = ByteArray(200)
        assertEquals(200, reader.readAt(500, buf2, 0, 200))
        assertArrayEquals(data.copyOfRange(500, 700), buf2)
        assertEquals(1, fake.readCalls)

        // Read spanning two chunks (900..1200) loads only chunk 1.
        val buf3 = ByteArray(300)
        assertEquals(300, reader.readAt(900, buf3, 0, 300))
        assertArrayEquals(data.copyOfRange(900, 1200), buf3)
        assertEquals(2, fake.readCalls)

        reader.close()
        assertEquals(true, fake.closed)
        assertEquals(-1, reader.readAt(0, buf1, 0, 10))
    }

    @Test
    fun handlesEofAndClampedReads() {
        val data = ByteArray(2500) { (it * 7).toByte() }
        val fake = FakeRemoteRandomAccess(data)
        val reader = BufferedRandomAccessReader(fake, chunkSize = 1024, maxCachedChunks = 4, maxNetworkBytes = 16 * 1024)

        val tail = ByteArray(500)
        val n = reader.readAt(2400, tail, 0, 500)
        assertEquals(100, n)
        assertArrayEquals(data.copyOfRange(2400, 2500), tail.copyOf(100))

        assertEquals(-1, reader.readAt(2500, tail, 0, 10))
        assertEquals(-1, reader.readAt(5000, tail, 0, 10))
        reader.close()
    }

    @Test
    fun enforcesNetworkByteBudget() {
        val data = ByteArray(10_000) { 1 }
        val fake = FakeRemoteRandomAccess(data)
        val reader = BufferedRandomAccessReader(
            source = fake,
            chunkSize = 1024,
            maxCachedChunks = 2,
            maxNetworkBytes = 2048 // allows only 2 chunks
        )

        val buf = ByteArray(64)
        assertEquals(64, reader.readAt(0, buf, 0, 64))
        assertEquals(64, reader.readAt(1024, buf, 0, 64))
        assertThrows(IOException::class.java) {
            reader.readAt(2048, buf, 0, 64)
        }
        reader.close()
    }
}
