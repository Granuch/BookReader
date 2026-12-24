package io.github.granuch.tomesmith.upload

import android.util.Log
import io.github.granuch.tomesmith.book.BookError
import io.github.granuch.tomesmith.book.BookException
import io.github.granuch.tomesmith.book.MAX_BOOK_BYTES
import io.github.granuch.tomesmith.data.OwnBooks
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.runBlocking

/** Puts what came over the Wi-Fi into the library, with the same checks as a book from another app. */
class BookReceiver(private val books: OwnBooks, private val directory: File) {
    /** Called on a thread of the server. Throws [IOException] when the upload breaks off or cannot be stored. */
    fun receive(name: String, size: Long, content: InputStream): Received {
        if (size > MAX_BOOK_BYTES) return Received.TOO_LARGE
        if (directory.usableSpace < size + SPARE_BYTES) return Received.NO_SPACE
        return try {
            runBlocking { books.add(name) { content } }
            Received.ADDED
        } catch (e: BookException) {
            Log.w("BookReceiver", "Not taken: ${e.error}")
            when (e.error) {
                BookError.PROTECTED, BookError.LOCKED -> Received.PROTECTED
                BookError.TOO_LARGE -> Received.TOO_LARGE
                BookError.DAMAGED, BookError.EMPTY -> Received.NOT_A_BOOK
            }
        } catch (e: RuntimeException) {
            // One strange file must not close the app.
            Log.e("BookReceiver", "Receiving failed", e)
            Received.FAILED
        }
    }

    private companion object {
        /** The phone needs some room for itself. */
        const val SPARE_BYTES = 200L * 1024 * 1024
    }
}
