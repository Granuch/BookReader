package io.github.granuch.tomesmith.upload

import android.util.Xml
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import io.github.granuch.tomesmith.book.MAX_BOOK_BYTES
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BookIndexer
import io.github.granuch.tomesmith.data.CoverStore
import io.github.granuch.tomesmith.data.OwnBooks
import java.io.EOFException
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookReceiverTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "receiver-test-${System.nanoTime()}").apply { mkdirs() }
    private val database = AppDatabase.open(context, File(directory, "library.db").path)
    private val library = database.library()
    private val kept = File(directory, "own")
    private val books = OwnBooks(library, BookIndexer(library, CoverStore(File(directory, "covers")), Fb2Parser { Xml.newPullParser() }, EpubParser()), kept, { true })
    private val receiver = BookReceiver(books, directory)

    @After fun close() {
        database.close()
        directory.deleteRecursively()
    }

    private fun receive(name: String, data: ByteArray) = receiver.receive(name, data.size.toLong(), data.inputStream())

    private fun titles() = runBlocking { library.books().first().map { it.title } }

    private val story = "The road went on and on.\n\n".repeat(400).toByteArray()

    @Test fun onlyBooksGetIntoTheLibrary() {
        assertEquals(Received.ADDED, receive("Story.txt", story))
        assertEquals("The same book again", Received.ADDED, receive("Copy.txt", story))
        assertEquals(Received.NOT_A_BOOK, receive("a.epub", ByteArray(9_000) { it.toByte() }))
        assertEquals(Received.NOT_A_BOOK, receive("b.epub", ByteArray(0)))
        assertEquals(listOf("Story"), titles())
        assertEquals("Nothing is left of the others", 1, kept.list()!!.size)
    }

    @Test fun nothingIsReadWhenThereIsNoRoom() {
        val untouched = object : InputStream() {
            override fun read(): Int = error("Must not be read")
        }
        assertEquals(Received.TOO_LARGE, receiver.receive("a", MAX_BOOK_BYTES + 1, untouched))
        assertEquals(Received.NO_SPACE, BookReceiver(books, File("/proc")).receive("a", 10, untouched))
    }

    @Test fun halfABookIsNoBook() {
        assertThrows(EOFException::class.java) { receiver.receive("Story.txt", story.size + 5L, BodyStream(story.inputStream(), story.size + 5L)) }
        assertEquals(emptyList<String>(), titles())
        assertEquals(0, kept.list()!!.size)
    }
}
