package io.github.granuch.tomesmith.library

import android.util.Xml
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import io.github.granuch.tomesmith.book.ReadingDirection
import io.github.granuch.tomesmith.book.textPdf
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BookCorrectionEntity
import io.github.granuch.tomesmith.data.BookDirectionEntity
import io.github.granuch.tomesmith.data.BookFolder
import io.github.granuch.tomesmith.data.BookIndexer
import io.github.granuch.tomesmith.data.BookRemover
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.BookmarkEntity
import io.github.granuch.tomesmith.data.CoverStore
import io.github.granuch.tomesmith.data.FakeFolder
import io.github.granuch.tomesmith.data.FolderAccess
import io.github.granuch.tomesmith.data.LibraryScanner
import io.github.granuch.tomesmith.data.OwnBooks
import io.github.granuch.tomesmith.data.OwnCoverEntity
import io.github.granuch.tomesmith.data.ReadingPositionEntity
import io.github.granuch.tomesmith.data.QuoteEntity
import io.github.granuch.tomesmith.data.Removal
import io.github.granuch.tomesmith.data.VersionKeptEntity
import io.github.granuch.tomesmith.reader.BookOpener
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VersionCleanerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "versions-test-${System.nanoTime()}").apply { mkdirs() }
    private val database = AppDatabase.open(context, File(directory, "library.db").path)
    private val library = database.library()
    private val reading = database.reading()
    private val settings = SettingsStore.open(File(directory, "test.preferences_pb"))
    private val folder = FakeFolder()
    private var writable = true
    private val access = object : FolderAccess {
        override fun keep(folder: String, write: Boolean) = Unit
        override fun release(folder: String) = Unit
        override fun has(folder: String, write: Boolean) = !write || writable
        override fun open(folder: String): BookFolder = this@VersionCleanerTest.folder
        override fun openForBackup(folder: String) = error("Not used")
    }
    private val fb2 = Fb2Parser { Xml.newPullParser() }
    private val indexer = BookIndexer(library, CoverStore(File(directory, "covers")), fb2, EpubParser())
    private val own = OwnBooks(library, indexer, File(directory, "own"), { true })
    private val opener = BookOpener(library, settings, access, own, fb2, EpubParser(), File(directory, "reader"))
    private val cleaner = VersionCleaner(library, reading, database.notes(), opener, BookRemover(library, settings, access, own))

    @After fun close() {
        database.close()
        directory.deleteRecursively()
    }

    private fun book(text: String, id: String = "urn:uuid:ABC") = "<FictionBook><description><title-info><author><last-name>Example</last-name></author><book-title>The Road</book-title></title-info>" +
        "<document-info><author><nickname>me</nickname></author><id>$id</id><version>1.0</version></document-info></description><body><section><p>$text</p></section></body></FictionBook>"

    /** Three versions with 100, 100 and 200 characters, from old to new, and another book. */
    private suspend fun scan(): List<Long> {
        settings.setFolder("folder")
        folder.put("1", "road.fb2", book("a".repeat(100)), modifiedAt = 1)
        folder.put("2", "road_1.fb2", book("b".repeat(100)), modifiedAt = 2)
        folder.put("3", "road_2.fb2", book("c".repeat(200)), modifiedAt = 3)
        folder.put("4", "other.fb2", book("d".repeat(10), id = "other"), modifiedAt = 4)
        LibraryScanner(library, indexer, File(directory, "tmp")).scan(folder)
        return library.versionFacts().first().sortedBy { it.modifiedAt }.map { it.id }
    }

    @Test fun theNewestVersionTakesOverWhatTheUserDid() = runBlocking {
        val (first, second, newest, _) = scan()
        val group = versions(library.versionFacts().first()).single()
        assertEquals(newest to listOf(second, first), group.newest.id to group.old.map { it.id })

        reading.savePosition(ReadingPositionEntity(first, 90, 100, 5))
        reading.savePosition(ReadingPositionEntity(second, 40, 100, 9))
        library.setStatus(second, BookStatus.READING)
        val shelf = library.saveShelf(null, "Drafts", listOf(first), setOf(first))
        library.saveCorrection(BookCorrectionEntity(second, title = "The Long Road"))
        library.addFavorite(first)
        library.saveOwnCover(OwnCoverEntity(second, "own-a.webp", byteArrayOf(1)))
        library.saveDirection(BookDirectionEntity(second, ReadingDirection.RIGHT_TO_LEFT))
        library.saveDirection(BookDirectionEntity(first, ReadingDirection.LEFT_TO_RIGHT))

        assertEquals(Removal.DONE, cleaner.clean(newest, listOf(second, first)))
        assertEquals(setOf("3", "4"), folder.files.keys)
        val book = library.shownBook(newest).first()!!
        assertEquals("The version read last counts", ReadingPositionEntity(newest, 80, 200, 9), reading.position(newest))
        assertEquals(BookStatus.READING, book.status)
        assertEquals("The Long Road", book.title)
        assertEquals("The newer version comes first", ReadingDirection.RIGHT_TO_LEFT, library.direction(newest))
        assertEquals(true, book.isOn(shelf))
        assertEquals(true to "own-a.webp", book.favorite to book.coverFile)
        assertEquals(emptyList<Any>(), versions(library.versionFacts().first()))
    }

    @Test fun bookmarksAndQuotesFindTheirWordsAgain() = runBlocking {
        settings.setFolder("folder")
        folder.put("1", "road.fb2", book("x".repeat(50) + " a bright morning and a dark night " + "y".repeat(15)), modifiedAt = 1)
        folder.put("2", "road_1.fb2", book("z".repeat(100) + " a new part, a bright morning and a long day " + "y".repeat(55)), modifiedAt = 2)
        LibraryScanner(library, indexer, File(directory, "tmp")).scan(folder)
        val (old, newest) = library.versionFacts().first().sortedBy { it.modifiedAt }.map { it.id }
        val notes = database.notes()
        reading.savePosition(ReadingPositionEntity(old, 10, 100, 9))
        notes.add(BookmarkEntity(bookId = old, charOffset = 53, excerpt = "bright morning\u2026", createdAt = 1))
        notes.add(BookmarkEntity(bookId = old, charOffset = 90, excerpt = "", createdAt = 2))
        notes.save(QuoteEntity(bookId = old, startOffset = 53, endOffset = 67, text = "bright morning", note = "Mine", createdAt = 3))
        notes.save(QuoteEntity(bookId = old, startOffset = 74, endOffset = 84, text = "dark night", note = null, createdAt = 4))

        assertEquals(Removal.DONE, cleaner.clean(newest, listOf(old)))
        assertEquals("Without words the same part of the book has to do", listOf(115 to "bright morning\u2026", 180 to ""), notes.bookmarks(newest).first().map { it.charOffset to it.excerpt })
        assertEquals(
            listOf(listOf("bright morning", "Mine", 115, 129), listOf("dark night", null, 148, 148)),
            notes.quotes(newest).first().map { listOf(it.text, it.note, it.startOffset, it.endOffset) },
        )
        assertEquals(0, notes.bookmarks(old).first().size + notes.quotes(old).first().size)
    }

    @Test fun aQuoteInAPdfKeepsItsWordsAndItsPage() = runBlocking {
        settings.setFolder("folder")
        folder.put("1", "map.pdf", textPdf(listOf("One"), listOf("A bright morning")), modifiedAt = 1)
        folder.put("2", "map_1.pdf", textPdf(listOf("One"), listOf("New"), listOf("New"), listOf("A bright morning")), modifiedAt = 2)
        LibraryScanner(library, indexer, File(directory, "tmp")).scan(folder)
        val (old, newest) = library.versionFacts().first().sortedBy { it.modifiedAt }.map { it.id }
        reading.savePosition(ReadingPositionEntity(old, 1, 2, 9))
        database.notes().save(QuoteEntity(bookId = old, startOffset = 1, endOffset = 2, text = "bright", note = "Mine", createdAt = 3, startLetter = 2, endLetter = 8))
        assertEquals(Removal.DONE, cleaner.clean(newest, listOf(old)))
        val quote = database.notes().quotes(newest).first().single()
        assertEquals("The same part of the book, and the reader looks for the words there", listOf("bright", "Mine", 2, 3, 2, 8), listOf(quote.text, quote.note, quote.startOffset, quote.endOffset, quote.startLetter, quote.endLetter))
    }

    @Test fun whatTheNewestHasItselfStays() = runBlocking {
        val (first, _, newest, _) = scan()
        reading.savePosition(ReadingPositionEntity(first, 90, 100, 9))
        library.setStatus(first, BookStatus.READING)
        library.saveCorrection(BookCorrectionEntity(first, title = "Old"))
        reading.savePosition(ReadingPositionEntity(newest, 5, 200, 3))
        library.setStatus(newest, BookStatus.READING)
        library.saveCorrection(BookCorrectionEntity(newest, title = "New"))
        cleaner.clean(newest, listOf(first))
        assertEquals(5, reading.position(newest)?.charOffset)
        assertEquals("New", library.title(newest))
    }

    @Test fun aVersionReadToTheEndSaysNothingAboutTheNewOne() = runBlocking {
        val (first, _, newest, _) = scan()
        reading.savePosition(ReadingPositionEntity(first, 99, 100, 9))
        library.setStatus(first, BookStatus.FINISHED)
        cleaner.clean(newest, listOf(first))
        assertNull(reading.position(newest))
        assertEquals(BookStatus.PLANNED, library.book(newest)?.status)
    }

    @Test fun nothingHappensWithoutThePermission() = runBlocking {
        val (first, _, newest, _) = scan()
        writable = false
        library.saveCorrection(BookCorrectionEntity(first, title = "Old"))
        assertEquals(Removal.NEEDS_PERMISSION, cleaner.clean(newest, listOf(first)))
        assertEquals(4, folder.files.size)
        assertNull(library.correction(newest))
        library.keepVersions(listOf(VersionKeptEntity(first)))
        library.keepVersions(listOf(VersionKeptEntity(first)))
        assertEquals(1, versions(library.versionFacts().first()).single().old.size)
    }
}
