package com.ch32studio

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Caps raw archive bytes as well as extracted entry sizes. It permits an EOF
 * check at the exact limit, but rejects the first byte beyond that limit.
 */
internal class BoundedInputStream(
    input: InputStream,
    private val maxBytes: Long
) : FilterInputStream(input) {
    private var bytesRead = 0L

    init {
        require(maxBytes > 0L) { "Input byte limit must be positive." }
    }

    override fun read(): Int {
        if (bytesRead >= maxBytes) {
            val extra = super.read()
            if (extra == -1) return -1
            throw IOException("Input exceeds the $maxBytes-byte archive limit.")
        }
        val value = super.read()
        if (value != -1) bytesRead++
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRead >= maxBytes) {
            val extra = super.read()
            if (extra == -1) return -1
            throw IOException("Input exceeds the $maxBytes-byte archive limit.")
        }
        val allowed = minOf(length.toLong(), maxBytes - bytesRead).toInt()
        val count = super.read(buffer, offset, allowed)
        if (count > 0) bytesRead += count
        return count
    }

    override fun skip(count: Long): Long {
        if (count <= 0L) return 0L
        val buffer = ByteArray(minOf(8192L, count).toInt())
        var skipped = 0L
        while (skipped < count) {
            val read = read(buffer, 0, minOf(buffer.size.toLong(), count - skipped).toInt())
            if (read < 0) break
            skipped += read
        }
        return skipped
    }
}
