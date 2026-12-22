package io.github.granuch.tomesmith.reader

import android.util.Xml
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BookFolder
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.CoverStore
import io.github.granuch.tomesmith.data.FakeFolder
import io.github.granuch.tomesmith.data.FolderAccess
import io.github.granuch.tomesmith.data.LibraryScanner
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookOpenerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "opener-test-${System.nanoTime()}")
    private val database = AppDatabase.open(context, NAME)
    private val settings = SettingsStore.open(File(directory, "test.preferences_pb"))
    private val folder = FakeFolder()
    private var allowed = true
    private val access = object : FolderAccess {
        override fun keep(folder: String, write: Boolean) = Unit
        override fun release(folder: String) = Unit
        override fun has(folder: String, write: Boolean) = allowed
        override fun open(folder: String): BookFolder = this@BookOpenerTest.folder
        override fun openForBackup(folder: String) = error("Not used")
    }
    private val fb2 = Fb2Parser { Xml.newPullParser() }
    private val opener = BookOpener(database.library(), settings, access, fb2, EpubParser(), File(directory, "reader"))

    @After fun close() {
        database.close()
        context.deleteDatabase(NAME)
        directory.deleteRecursively()
    }

    private fun book(text: String) = "<FictionBook xmlns:l=\"http://www.w3.org/1999/xlink\"><description><title-info><book-title>Book</book-title></title-info></description>" +
        "<body><section><p>$text</p><image l:href=\"#p\"/></section></body><binary id=\"p\">AQID</binary></FictionBook>"

    private fun addBook(): Long = runBlocking {
        settings.setFolder("folder")
        folder.put("1", "a.fb2", book("Text"))
        LibraryScanner(database.library(), CoverStore(File(directory, "covers")), fb2, EpubParser(), File(directory, "tmp")).scan(folder)
        database.library().books().first().single().id
    }

    @Test fun opensTheTextAndPictures() = runBlocking {
        val book = opener.open(addBook())
        assertEquals("Book", book.title)
        assertEquals(4, book.content.length)
        assertArrayEquals(byteArrayOf(1, 2, 3), book.image("p"))
        assertNull(book.image("other"))
        book.close()
        assertNull(book.image("p"))
    }

    @Test fun anOpenedBookOpensAgainWithoutTheFolder() = runBlocking {
        val id = addBook()
        opener.open(id).close()
        allowed = false
        folder.files.clear()
        assertEquals(4, opener.open(id).content.length)
    }

    @Test fun aReplacedFileIsNotOpenedAsTheOldBook() {
        val id = addBook()
        folder.put("1", "a.fb2", book("Another text"))
        assertThrows(BookChangedException::class.java) { runBlocking { opener.open(id) } }
        // The wrong copy must not be left for the next time.
        assertThrows(BookChangedException::class.java) { runBlocking { opener.open(id) } }
    }

    @Test fun lostAccessIsAnError() {
        val id = addBook()
        allowed = false
        assertThrows(IOException::class.java) { runBlocking { opener.open(id) } }
    }

    @Test fun shownPagesAreSavedInOrderWithTheStatus() = runBlocking {
        val id = addBook()
        val job = Job()
        var time = 0L
        val recorder = ReadingRecorder(CoroutineScope(Dispatchers.Main + job), database.library(), database.reading()) { ++time }
        withContext(Dispatchers.Main) { for (i in 0 until 20) recorder.pageShown(id, Page(i * 10, i * 10 + 10), i * 10, 300) }
        job.children.toList().joinAll()
        assertEquals(190, database.reading().position(id)?.charOffset)
        assertEquals(BookStatus.READING, database.library().book(id)?.status)
        assertEquals(id, database.reading().lastBook())
        withContext(Dispatchers.Main) { recorder.pageShown(id, Page(290, 300), 290, 300) }
        job.children.toList().joinAll()
        assertEquals(BookStatus.FINISHED, database.library().book(id)?.status)
        assertNull(database.reading().lastBook())
    }

    @Test fun readingTimeIsSavedOnceForAnInterruptedPage() = runBlocking {
        val id = addBook()
        val job = Job()
        var time = 900_000L * 1_000
        val recorder = ReadingRecorder(CoroutineScope(Dispatchers.Main + job), database.library(), database.reading(), { time }, { time })
        withContext(Dispatchers.Main) {
            recorder.resumed()
            recorder.pageShown(id, Page(0, 10), 0, 300)
            time += 10_000
            recorder.paused()
            time += 10_000
            recorder.resumed()
            time += 5_000
            recorder.pageShown(id, Page(10, 20), 10, 300)
            time += 1_000
            recorder.pageShown(id, Page(20, 30), 20, 300)
            time += 7_000
            recorder.closed()
        }
        job.children.toList().joinAll()
        val times = database.reading().readTimes().first().single()
        // 15 seconds on the first page, 7 on the last; the second was left too quickly.
        assertEquals(22_000, times.readMs)
        assertEquals(900_000L * 1_000, times.startedAt)
        assertEquals(java.time.ZoneId.systemDefault().id, times.zone)
        assertEquals(listOf(id), database.library().readBooks().first().map { it.id })
    }

    private companion object {
        const val NAME = "opener-test.db"
    }
}
