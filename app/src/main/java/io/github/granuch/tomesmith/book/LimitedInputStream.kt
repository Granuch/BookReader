package io.github.granuch.tomesmith.book

import java.io.FilterInputStream
import java.io.InputStream

internal const val MAX_BOOK_BYTES = 300L * 1024 * 1024

/** Stops a small archive that unpacks into an enormous file. */
internal class LimitedInputStream(input: InputStream, private var left: Long) : FilterInputStream(input) {
    override fun read(): Int = super.read().also { if (it >= 0) count(1) }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        super.read(buffer, offset, length).also { if (it > 0) count(it) }

    override fun markSupported() = false

    private fun count(bytes: Int) {
        left -= bytes
        if (left < 0) throw BookException(BookError.TOO_LARGE, "The file is too large")
    }
}
