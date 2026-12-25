package io.github.granuch.tomesmith.data

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertArrayEquals
import android.graphics.Bitmap
import android.util.Xml
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.BookError
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a device against the real SQLite engine. */
@RunWith(AndroidJUnit4::class)
class LibraryScannerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "scanner-test")
    private lateinit var database: AppDatabase
    private lateinit var scanner: LibraryScanner
    private val folder = FakeFolder()

    @Before fun open() {
        context.deleteDatabase(NAME)
        directory.deleteRecursively()
        database = AppDatabase.open(context, NAME)
        scanner = LibraryScanner(database.library(), BookIndexer(database.library(), CoverStore(File(directory, "covers")), Fb2Parser { Xml.newPullParser() }, EpubParser()), File(directory, "tmp"))
    }

    @After fun close() {
        database.close()
        context.deleteDatabase(NAME)
        directory.deleteRecursively()
    }

    private fun fb2(title: String, author: String = "Чехов", series: String = "") =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?><FictionBook><description><title-info><author><first-name>Антон</first-name><last-name>$author</last-name></author>" +
            "<author><last-name>Второй</last-name></author><book-title>$title</book-title>$series</title-info></description><body><section><p>$title</p></section></body></FictionBook>"

    private fun scan() = runBlocking { scanner.scan(folder) }

    private fun books() = runBlocking { database.library().books().first() }

    @Test fun addsBooksAndIgnoresOtherFiles() {
        folder.put("1", "a.fb2", fb2("Степь"))
        folder.put("2", "photo.jpg", "x")
        assertEquals(ScanResult(1, 0, 0), scan())
        val book = books().single()
        assertEquals("Степь", book.title)
        assertEquals("Антон Чехов, Второй", book.authors)
        assertEquals(BookStatus.PLANNED, book.status)
    }

    @Test fun booksFoundTogetherAreSortedByTitle() {
        folder.put("1", "a.fb2", fb2("Б"))
        folder.put("2", "b.fb2", fb2("В"))
        folder.put("3", "c.fb2", fb2("А"))
        scan()
        assertEquals(listOf("А", "Б", "В"), books().map { it.title })
    }

    @Test fun doesNotReadUnchangedFilesAgain() {
        folder.put("1", "a.fb2", fb2("Степь"))
        scan()
        scan()
        assertEquals(1, folder.opened)
        folder.put("1", "a.fb2", fb2("Степь"), modifiedAt = 2)
        scan()
        assertEquals(2, folder.opened)
        assertEquals(1, books().size)
    }

    @Test fun movedBookKeepsItsPosition() = runBlocking {
        folder.put("1", "a.fb2", fb2("Степь"))
        scan()
        val id = books().single().id
        database.reading().savePosition(ReadingPositionEntity(id, 120, 500, 7))
        folder.files.clear()
        folder.put("2", "renamed.fb2", fb2("Степь"), path = "Classics")
        assertEquals(ScanResult(1, 1, 0), scan())
        val book = books().single()
        assertEquals(id, book.id)
        assertEquals(120, book.charOffset)
    }

    @Test fun deletedBookIsHiddenButRemembered() = runBlocking {
        folder.put("1", "a.fb2", fb2("Степь"))
        scan()
        val id = books().single().id
        // A folder without anything would not be believed.
        folder.put("2", "photo.jpg", "x")
        val session = database.reading().startSession(ReadingSessionEntity(bookId = id, startedAt = 1, zone = "UTC"))
        database.reading().addVisit(PageVisitEntity(sessionId = session, openedAt = 1, shownMs = 9, countedMs = 9, startOffset = 0, endOffset = 5))
        database.reading().savePosition(ReadingPositionEntity(id, 3, 5, 7))
        val saved = folder.files.toMap()
        folder.files.remove("1")
        scan()
        assertTrue(books().isEmpty())
        assertNull(database.reading().lastBook())
        folder.files.putAll(saved)
        scan()
        assertEquals(id, books().single().id)
        assertEquals(id, database.reading().lastBook())
        assertEquals(3, database.reading().position(id)?.charOffset)
    }

    @Test fun unreadableFolderRemovesNothing() {
        folder.put("1", "a.fb2", fb2("Степь"))
        scan()
        folder.broken = true
        assertThrows(IOException::class.java) { scan() }
        assertEquals(1, books().size)
    }

    /** Seen on a phone on 2026-12-26: an empty list without any error hid the whole library. */
    @Test fun aListWithoutFilesThatAreThereRemovesNothing() {
        for (i in 1..3) folder.put("$i", "$i.fb2", fb2("Book $i"))
        scan()
        folder.unlisted = setOf("1", "2", "3")
        assertThrows(IOException::class.java) { scan() }
        assertEquals("Nothing is listed", 3, books().size)
        folder.unlisted = setOf("2")
        assertThrows(IOException::class.java) { scan() }
        assertEquals("One folder inside is not listed", 3, books().size)
        folder.unlisted = emptySet()
        folder.files.remove("2")
        assertEquals(ScanResult(0, 1, 0), scan())
        assertEquals("What is really gone goes", listOf("Book 1", "Book 3"), books().map { it.title }.sorted())
        folder.files.clear()
        assertThrows(IOException::class.java) { scan() }
        assertEquals(2, books().size)
    }

    @Test fun damagedFileDoesNotStopTheScan() = runBlocking {
        folder.put("1", "bad.fb2", "not a book")
        folder.put("2", "bad.epub", "not a book")
        folder.put("3", "good.fb2", fb2("Степь"))
        assertEquals(ScanResult(1, 0, 2), scan())
        assertEquals(1, books().size)
        assertEquals(listOf(BookError.DAMAGED, BookError.DAMAGED), database.library().brokenFiles().first().map { it.error })
        scan()
        assertEquals(3, folder.opened)
    }

    @Test fun aMissingCoverIsExtractedAgain() {
        val picture = java.io.ByteArrayOutputStream().also {
            android.graphics.Bitmap.createBitmap(20, 30, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val data = java.util.Base64.getEncoder().encodeToString(picture)
        folder.put(
            "1", "a.fb2",
            "<FictionBook xmlns:l=\"x\"><description><title-info><book-title>A</book-title><coverpage><image l:href=\"#c\"/></coverpage></title-info></description>" +
                "<body><section><p>A</p></section></body><binary id=\"c\">$data</binary></FictionBook>",
        )
        scan()
        val cover = File(File(directory, "covers"), books().single().coverFile!!)
        assertTrue(cover.delete())
        scan()
        assertTrue(cover.exists())
        scan()
        assertEquals(2, folder.opened)
    }

    @Test fun sameBookTwiceIsShownOnce() {
        folder.put("1", "a.fb2", fb2("Степь"))
        folder.put("2", "b.fb2", fb2("Степь"), path = "Copy")
        scan()
        assertEquals(1, books().size)
        folder.files.remove("1")
        scan()
        assertEquals(1, books().size)
    }

    @Test fun booksShareAuthorsAndSeries() = runBlocking {
        folder.put("1", "a.fb2", fb2("Степь", series = "<sequence name=\"Повести\" number=\"1\"/>"))
        folder.put("2", "b.fb2", fb2("Дуэль", series = "<sequence name=\"Повести\" number=\"2\"/>"))
        scan()
        val entities = books().map { database.library().book(it.id)!! }
        assertEquals(1, entities.map { it.seriesId }.toSet().size)
        assertEquals(setOf(1.0, 2.0), entities.map { it.seriesNumber }.toSet())
        // The library screen gets the same, together with the first author in alphabetical form.
        val shown = books().sortedBy { it.seriesNumber }
        assertEquals(listOf("Повести" to 1.0, "Повести" to 2.0), shown.map { it.series to it.seriesNumber })
        assertEquals(setOf("Чехов, Антон"), shown.map { it.authorSort }.toSet())
    }

    @Test fun correctionsGoBeforeTheFileAndSurviveANewScan() = runBlocking {
        val library = database.library()
        folder.put("1", "a.fb2", fb2("Стeпь", series = "<sequence name=\"Повести\" number=\"1\"/>"))
        scan()
        val id = books().single().id
        library.saveCorrection(BookCorrectionEntity(id, title = "Степь", authors = "Антон Павлович Чехов\nКто-то Ещё", authorSort = "Чехов, Антон Павлович"))
        fun check(book: LibraryBook) {
            assertEquals("Степь", book.title)
            assertEquals("Антон Павлович Чехов, Кто-то Ещё", book.authors)
            assertEquals("Чехов, Антон Павлович", book.authorSort)
            assertEquals("Not corrected, so it follows the file", "Повести" to 1.0, book.series to book.seriesNumber)
        }
        check(books().single())
        // The file is read again, and then it is moved.
        folder.put("1", "a.fb2", fb2("Стeпь", series = "<sequence name=\"Повести\" number=\"1\"/>"), modifiedAt = 2)
        scan()
        folder.files.clear()
        folder.put("2", "b.fb2", fb2("Стeпь", series = "<sequence name=\"Повести\" number=\"1\"/>"))
        scan()
        assertEquals(3, folder.opened)
        check(books().single())
        check(library.shownBook(id).first()!!)
        assertEquals("Степь", library.title(id))
        // What the file says is still known, so everything can go back.
        assertEquals(FileMetadata("Стeпь", "Антон Чехов\nВторой", "Повести", 1.0), library.fileMetadata(id))
        library.removeCorrection(id)
        assertEquals("Стeпь", books().single().title)
        assertEquals("Стeпь", library.title(id))
    }

    private fun bare(title: String, text: String = "Text") = "<FictionBook><description><title-info>$title</title-info></description><body><section><p>$text</p></section></body></FictionBook>"

    @Test fun theNameOfTheFileFillsWhatTheBookDoesNotSay() {
        folder.put("1", "Антон Чехов - Степь.fb2", bare(""))
        folder.put("2", "Jules Verne - The Mill.fb2", bare("<author><nickname>Unknown</nickname></author><book-title>Unknown</book-title>"))
        folder.put("3", "Anna Example - Letters.fb2", bare("<book-title>LETTERS</book-title>"))
        folder.put("4", "Anna Example - Something.fb2", bare("<book-title>Another Title</book-title>", "Other"))
        folder.put("5", "12345678.fb2", bare("<book-title>Unknown</book-title>", "Third"))
        folder.put("6", "Wrong Name - Wrong.fb2", fb2("Степь"))
        scan()
        assertEquals(
            setOf("Степь" to "Антон Чехов", "The Mill" to "Jules Verne", "LETTERS" to "Anna Example", "Another Title" to null, "Unknown" to null, "Степь" to "Антон Чехов, Второй"),
            books().map { it.title to it.authors }.toSet(),
        )
        assertEquals("Verne, Jules", books().single { it.title == "The Mill" }.authorSort)
    }

    /** What an update of the app learns has to reach the books that are there already, but not over the user. */
    @Test fun booksThatAreThereAlreadyLearnTheirNames() = runBlocking {
        folder.put("1", "Anton Chekhov - The Steppe.fb2", bare("<book-title>Unknown</book-title>"))
        folder.put("2", "Jules Verne - The Mill.fb2", bare("<book-title>Unknown</book-title>", "Other"))
        scan()
        val library = database.library()
        val (steppe, mill) = books().sortedBy { it.authorSort }
        for (book in listOf(steppe, mill)) library.updateMetadata(book.id, "Unknown", null, null, null, null, null, version = 2, identifier = null)
        library.saveCorrection(BookCorrectionEntity(mill.id, title = "Mine"))
        scan()
        assertEquals(listOf("The Steppe", "Mine"), books().sortedBy { it.authorSort }.map { it.title })
    }

    private fun picture(width: Int, height: Int) = ByteArrayOutputStream().also { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    @Test fun aChosenCoverGoesBeforeTheBookAndSurvivesALostFile() = runBlocking {
        folder.put("1", "a.fb2", fb2("Степь"))
        scan()
        val id = books().single().id
        val store = CoverStore(File(directory, "covers"))
        val covers = OwnCovers(database.library(), store)
        assertEquals(false, covers.set(id, "no picture".toByteArray()))
        assertNull(books().single().coverFile)
        assertEquals(true, covers.set(id, picture(900, 1300)))
        val name = books().single().coverFile!!
        // A new scan, as after an update of the app, reads the book again.
        database.library().updateMetadata(id, "Степь", null, null, null, null, null, version = 1, identifier = null)
        scan()
        assertEquals(name, books().single().coverFile)
        // After a restore on another phone only the database is there.
        val file = store.file(name)
        val before = file.readBytes()
        file.delete()
        covers.tidy()
        assertArrayEquals(before, file.readBytes())
        covers.set(id, picture(600, 900))
        assertNotEquals("Another picture has to be seen at once", name, books().single().coverFile)
        covers.remove(id)
        assertNull(books().single().coverFile)
    }

    @Test fun aGuessedCoverHasToLookLikeOne() {
        val covers = CoverStore(File(directory, "guessed"))
        assertNotNull(covers.save("a", picture(600, 900), guessed = true))
        for ((width, height) in listOf(60 to 90, 900 to 600, 600 to 600, 300 to 1200)) assertNull("$width x $height", covers.save("b", picture(width, height), guessed = true))
        assertNotNull("A real one may look as it likes", covers.save("c", picture(60, 60)))
    }

    @Test fun aCorrectionCanSayThatThereIsNoAuthorAndNoSeries() = runBlocking {
        folder.put("1", "a.fb2", fb2("Степь", series = "<sequence name=\"Повести\" number=\"1\"/>"))
        scan()
        database.library().saveCorrection(BookCorrectionEntity(books().single().id, authors = "", series = ""))
        val book = books().single()
        assertEquals("Степь", book.title)
        assertEquals(listOf(null, null, null, null), listOf(book.authors, book.authorSort, book.series, book.seriesNumber))
    }

    @Test fun aShelfKeepsABookWhoseFileIsGone() = runBlocking {
        val library = database.library()
        folder.put("1", "a.fb2", fb2("А"))
        folder.put("2", "b.fb2", fb2("Б"))
        scan()
        val (a, b) = books().sortedBy { it.title }.map { it.id }
        val shelf = library.saveShelf(null, "Дача", listOf(a, b), setOf(a, b))
        val second = library.saveShelf(null, "Второе", listOf(a, b), setOf(b))
        fun onShelf(id: Long) = books().filter { it.isOn(id) }.map { it.title }.sorted()
        assertEquals(listOf("А", "Б") to listOf("Б"), onShelf(shelf) to onShelf(second))

        // The form shows only the other book, and the user takes it down.
        val file = folder.files.remove("1")!!
        scan()
        assertEquals(shelf, library.saveShelf(shelf, "На даче", listOf(b), emptySet()))
        folder.files["1"] = file
        scan()
        assertEquals(listOf("А") to listOf("Б"), onShelf(shelf) to onShelf(second))
        assertEquals(setOf("На даче", "Второе"), library.shelves().first().map { it.name }.toSet())

        library.removeShelf(second)
        assertEquals(listOf("А", "Б"), books().map { it.title }.sorted())
        assertEquals(listOf(listOf(shelf.toString()), null), books().sortedBy { it.title }.map { it.shelves?.lines() })
    }

    @Test fun aTextIsABookUnlessItIsVeryShort() = runBlocking {
        folder.put("1", "Дорога.txt", "Из города выехала бричка.\n".repeat(200))
        folder.put("2", "log.txt", "started")
        folder.put("3", "empty.txt", " \n".repeat(4000))
        assertEquals(ScanResult(1, 0, 1), scan())
        assertEquals("Дорога" to BookFormat.TXT, books().single().let { it.title to it.format })
        assertEquals(listOf(BookError.EMPTY), database.library().brokenFiles().first().map { it.error })
    }

    @Test fun genresReachTheLibrary() {
        folder.put("1", "a.fb2", fb2("Степь").replace("<title-info>", "<title-info><genre>sf_history</genre><genre>prose_classic</genre>"))
        folder.put("2", "b.fb2", fb2("Дуэль"))
        scan()
        assertEquals(setOf(setOf("sf_history", "prose_classic"), null), books().map { it.genres?.lines()?.toSet() }.toSet())
    }

    private companion object {
        const val NAME = "scanner-test.db"
    }
}
