package com.ch32studio

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BoundedInputStreamTest {
    @Test
    fun acceptsInputExactlyAtLimit() {
        val input = BoundedInputStream(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 3)
        assertArrayEquals(byteArrayOf(1, 2, 3), input.readBytes())
    }

    @Test
    fun rejectsFirstByteBeyondLimitForBulkReads() {
        val input = BoundedInputStream(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)), 3)
        assertThrows(IOException::class.java) { input.readBytes() }
    }

    @Test
    fun rejectsFirstByteBeyondLimitForSingleByteReads() {
        val input = BoundedInputStream(ByteArrayInputStream(byteArrayOf(1, 2)), 1)
        assertEquals(1, input.read())
        assertThrows(IOException::class.java) { input.read() }
    }

    @Test
    fun skipCannotBypassTheLimit() {
        val input = BoundedInputStream(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 2)
        assertEquals(2L, input.skip(2))
        assertThrows(IOException::class.java) { input.read() }
    }

    @Test
    fun rejectsNonPositiveLimit() {
        assertThrows(IllegalArgumentException::class.java) {
            BoundedInputStream(ByteArrayInputStream(byteArrayOf(1)), 0)
        }
    }
}
