package io.github.granuch.tomesmith.reader

import android.graphics.Color
import android.os.Build
import android.os.ext.SdkExtensions
import android.util.Xml
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.BookClues
import io.github.granuch.tomesmith.book.BookError
import io.github.granuch.tomesmith.book.BookException
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import io.github.granuch.tomesmith.book.PASSWORD
import io.github.granuch.tomesmith.book.ReadingDirection
import io.github.granuch.tomesmith.book.TextEncoding
import io.github.granuch.tomesmith.book.comic
import io.github.granuch.tomesmith.book.lockedPdf
import io.github.granuch.tomesmith.book.page
import io.github.granuch.tomesmith.book.pdf
import io.github.granuch.tomesmith.book.textPdf
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BookCorrectionEntity
import io.github.granuch.tomesmith.data.BookEncodingEntity
import io.github.granuch.tomesmith.data.BookFolder
import io.github.granuch.tomesmith.data.BookIndexer
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.CoverStore
import io.github.granuch.tomesmith.data.FakeFolder
import io.github.granuch.tomesmith.data.FolderAccess
import io.github.granuch.tomesmith.data.ForeignProgress
import io.github.granuch.tomesmith.data.LibraryScanner
import io.github.granuch.tomesmith.data.OwnBooks
import io.github.granuch.tomesmith.data.ReadingPositionEntity
import io.github.granuch.tomesmith.data.ScanResult
import io.github.granuch.tomesmith.library.BookSearch
import io.github.granuch.tomesmith.library.ProgressTransfer
import io.github.granuch.tomesmith.library.SeriesFinder
import io.github.granuch.tomesmith.library.TransferPlan
import io.github.granuch.tomesmith.library.withoutData
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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
    private val indexer = BookIndexer(database.library(), CoverStore(File(directory, "covers")), fb2, EpubParser())
    private val own = OwnBooks(database.library(), indexer, File(directory, "own"), { allowed })
    private val opener = BookOpener(database.library(), settings, access, own, fb2, EpubParser(), File(directory, "reader"))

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
        LibraryScanner(database.library(), indexer, File(directory, "tmp")).scan(folder)
        database.library().books().first().single().id
    }

    @Test fun opensTheTextAndPictures() = runBlocking {
        val book = opener.open(addBook())
        assertEquals("Book", book.title)
        // The picture counts as one character.
        assertEquals("Text".length + 1, book.content.length)
        assertArrayEquals(byteArrayOf(1, 2, 3), book.image("p"))
        assertNull(book.image("other"))
        book.close()
        assertNull(book.image("p"))
    }

    @Test fun theCorrectedTitleIsShown() = runBlocking {
        val id = addBook()
        database.library().saveCorrection(BookCorrectionEntity(id, title = "Better"))
        opener.open(id).use { assertEquals("Better", it.title) }
    }

    @Test fun theSearchInAllBooksGoesOnWhereABookCannotBeRead() = runBlocking {
        settings.setFolder("folder")
        folder.put("1", "a.fb2", book("One lamp</p><p>Nothing here</p><p>and the LAMP again"))
        folder.put("2", "b.pdf", textPdf(listOf("No light"), listOf("A lamp and a lamp")))
        folder.put("3", "c.cbz", comic("1.png" to page(100, 150, Color.RED)))
        folder.put("4", "d.txt", "A text without it. ".repeat(300))
        folder.put("5", "e.fb2", book("A lamp that is gone"))
        LibraryScanner(database.library(), indexer, File(directory, "tmp")).scan(folder)
        val names = database.library().files().associate { it.bookId!! to it.name }
        folder.files.remove("5")
        val states = BookSearch(database.library(), opener).find("lamp").toList()
        val end = states.last()
        assertEquals("After every book", (0..5).toList(), states.map { it.done })
        assertEquals(false, end.running)
        assertTrue(states.dropLast(1).all { it.running })
        val found = end.found.associate { names[it.book.id] to it.hits.map { hit -> Triple(hit.start, hit.nth, hit.match) } }
        assertEquals(listOf(Triple(4, 0, "lamp"), Triple(28, 0, "LAMP")), found["a.fb2"])
        val letters = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM || SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13
        assertEquals("On the second page", if (letters) listOf(Triple(1, 0, "lamp"), Triple(1, 1, "lamp")) else null, found["b.pdf"])
        assertEquals("The comic and the missing file", if (letters) 2 else 3, end.skipped)
        assertEquals(if (letters) 2 else 1, found.size)
        assertEquals(if (letters) 4 else 2, end.places)
    }

    @Test fun theTextTellsWhatTheBookIs() = runBlocking {
        settings.setFolder("folder")
        folder.put("1", "Unknown - Adm123.fb2", book("А. П. Чехов</p><p>Степь</p><p>ISBN 978-0-14-143951-8</p><p>I</p><p>Text"))
        folder.put("2", "Unknown - Adm124.pdf", textPdf(listOf("The Steppe", "by Anton Chekhov"), listOf("Text")))
        folder.put("3", "Unknown - Adm125.cbz", comic("1.png" to page(100, 150, Color.RED)))
        LibraryScanner(database.library(), indexer, File(directory, "tmp")).scan(folder)
        val ids = database.library().files().associate { it.documentId to it.bookId!! }
        assertEquals(BookClues("Степь", "А. П. Чехов", "9780141439518"), opener.clues(ids.getValue("1")))
        // Older versions of Android cannot tell the letters of a page.
        val expected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM || SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13) BookClues("The Steppe", "Anton Chekhov") else BookClues()
        assertEquals(expected, opener.clues(ids.getValue("2")))
        assertEquals(BookClues(), opener.clues(ids.getValue("3")))
    }

    @Test fun aVolumeFindsItsSeriesByTheNames() = runBlocking {
        settings.setFolder("folder")
        fun volume(vararg names: String) = List(5) { names.joinToString(" ") { "then $it went on, and the road was long." } }.joinToString("</p><p>")
        fun named(title: String, author: String, text: String) = book(text).replace("<book-title>Book</book-title>", "<author><nickname>$author</nickname></author><book-title>$title</book-title>")
        val people = arrayOf("Maren", "Oswin", "Tilda", "Brannoc", "Ysolde", "Kestrel")
        folder.put("1", "Unknown.fb2", named("Unknown", "Adm123", volume(*people, "Harrow")))
        folder.put("2", "a.fb2", named("The School", "Ann Example", volume(*people, "Lorimer")))
        folder.put("3", "b.fb2", named("The Road", "Somebody Else", volume("Vesper", "Quill", "Ambrose", "Maren", "Oswin", "Tilda", "Rowan")))
        folder.put("4", "9f86d081884c7d659a2feaa0c55ad015.fb2", named("9f86d081884c7d659a2feaa0c55ad015", "Alex", volume(*people, "Harrow", "Finch")))
        LibraryScanner(database.library(), indexer, File(directory, "tmp")).scan(folder)
        val library = database.library()
        val bare = withoutData(library.books().first(), emptyList()).map { it.title }
        assertEquals("Whoever has made a file is not its author", listOf("9f86d081884c7d659a2feaa0c55ad015", "Unknown"), bare)
        val id = library.files().single { it.documentId == "1" }.bookId!!
        val names = opener.clues(id).names
        val finder = SeriesFinder(library, opener)
        assertEquals("Not the one that knows nothing itself", listOf("The School"), finder.find(id, names).toList().map { it.title })
        assertEquals("Every book is read once", 2, library.names().size)
        allowed = false
        assertEquals("And then it does not have to be there", listOf("The School"), finder.find(id, names).toList().map { it.title })
        assertEquals(0, finder.find(id, emptyMap()).toList().size)
    }

    @Test fun progressOfAnotherReaderIsTakenOver() = runBlocking {
        val id = addBook()
        fun sha1() = MessageDigest.getInstance("SHA-1").digest(folder.files.getValue("1").second).toHexString()
        val hash = sha1()
        val transfer = ProgressTransfer(database.library(), database.reading(), opener)
        assertEquals("Another book, and one that was never begun", TransferPlan(emptyList(), 0, missing = 1), transfer.prepare(listOf(ForeignProgress("0".repeat(40), 1, 2, 9), ForeignProgress("1".repeat(40), 0, 2, 9))) { _, _ -> })

        val plan = transfer.prepare(listOf(ForeignProgress(hash, 3, 5, 9))) { _, _ -> }
        assertEquals(0, plan.missing)
        assertEquals(listOf(Triple("Book", 0, 60)), plan.books.map { Triple(it.title, it.from, it.to) })
        assertNull("Looking changes nothing", database.reading().position(id))
        transfer.apply(plan)
        assertEquals(ReadingPositionEntity(id, 3, 5, 9), database.reading().position(id))
        assertEquals(BookStatus.READING, database.library().book(id)?.status)

        folder.put("1", "a.fb2", "not a book")
        assertEquals("A broken file", TransferPlan(emptyList(), 1, missing = 1), transfer.prepare(listOf(ForeignProgress(sha1(), 5, 5, 9))) { _, _ -> })
        allowed = false
        assertEquals("The file is out of reach", TransferPlan(emptyList(), 1, missing = 1), transfer.prepare(listOf(ForeignProgress(hash, 5, 5, 9))) { _, _ -> })
    }

    @Test fun aPdfIsReadByPages() = runBlocking {
        settings.setFolder("folder")
        folder.put("1", "Map.pdf", pdf(300 to 400, 300 to 400, 300 to 400))
        LibraryScanner(database.library(), indexer, File(directory, "tmp")).scan(folder)
        val book = database.library().books().first().single()
        assertEquals("Map", book.title)
        assertTrue("The cover is the first page", File(File(directory, "covers"), book.coverFile!!).exists())
        opener.open(book.id).use {
            assertEquals(3, it.content.length)
            assertEquals(3, it.pages?.pageCount)
        }
        val hash = MessageDigest.getInstance("SHA-1").digest(folder.files.getValue("1").second).toHexString()
        val plan = ProgressTransfer(database.library(), database.reading(), opener).prepare(listOf(ForeignProgress(hash, 2, 3, 9))) { _, _ -> }
        assertEquals("Page 3 of 3 comes next", 2, plan.books.single().change.position.charOffset)
    }

    @Test fun aPdfWithAPasswordIsABookThatAsksForIt() = runBlocking {
        settings.setFolder("folder")
        folder.put("1", "Secret.pdf", lockedPdf)
        val scanner = LibraryScanner(database.library(), indexer, File(directory, "tmp"))
        assertEquals(ScanResult(1, 0, 0), scanner.scan(folder))
        val book = database.library().books().first().single()
        assertEquals("Secret" to null, book.title to book.coverFile)
        assertEquals(BookError.LOCKED, assertThrows(BookException::class.java) { runBlocking { opener.open(book.id) } }.error)
        opener.open(book.id, PASSWORD).use { assertEquals(1, it.content.length) }
        val scope = CoroutineScope(Job() + Dispatchers.Main)
        val recorder = ReadingRecorder(scope, database.library(), database.reading())
        withContext(Dispatchers.Main) {
            val reader = ReaderViewModel(book.id, opener, database.library(), database.reading(), recorder, {}, SavedStateHandle())
            assertEquals(ReaderState.Locked(possible = true), reader.state.first { it !is ReaderState.Loading })
            reader.unlock("wrong")
            assertEquals(ReaderState.Locked(possible = true, wrong = true), reader.state.first { it is ReaderState.Locked && it.wrong && !it.opening })
            reader.unlock(PASSWORD)
            (reader.state.first { it is ReaderState.Ready } as ReaderState.Ready).book.close()
        }
        scope.cancel()
        // An older version has taken it for a broken file.
        val row = database.library().files().single()
        database.library().saveFile(row.copy(bookId = null, error = BookError.PROTECTED))
        assertEquals(ScanResult(1, 0, 0), scanner.scan(folder))
        assertEquals(book.id, database.library().files().single().bookId)
    }

    @Test fun aComicIsReadByPagesAndInItsDirection() = runBlocking {
        settings.setFolder("folder")
        val pages = Array(3) { "Chapter ${it / 2 + 1}/$it.png" to page(30, 40, Color.RED) }
        folder.put("1", "Road v1.cbz", comic(*pages))
        folder.put("2", "b.CBZ", comic(*pages, "ComicInfo.xml" to "<ComicInfo><Series>River</Series><Number>2</Number><Writer>Anna Example</Writer><Manga>YesAndRightToLeft</Manga></ComicInfo>".toByteArray()))
        folder.put("3", "empty.cbz", comic("read me.txt" to byteArrayOf(1)))
        assertEquals(ScanResult(2, 0, 1), LibraryScanner(database.library(), indexer, File(directory, "tmp")).scan(folder))
        val (manga, comic) = database.library().books().first().sortedBy { it.title }
        assertEquals(listOf("River 2", "Anna Example", "River", 2.0, BookFormat.CBZ), listOf(manga.title, manga.authors, manga.series, manga.seriesNumber, manga.format))
        assertEquals("Road v1" to null, comic.title to comic.authors)
        assertTrue("The cover is the first page", File(File(directory, "covers"), comic.coverFile!!).exists())
        opener.open(comic.id).use {
            assertEquals(listOf(3, 3), listOf(it.content.length, it.pages?.pageCount))
            assertEquals(listOf("Chapter 1" to 0, "Chapter 2" to 2), it.content.chapters.map { chapter -> chapter.title to chapter.start })
            assertEquals(ReadingDirection.LEFT_TO_RIGHT, it.direction)
        }
        assertEquals("The file says so", ReadingDirection.RIGHT_TO_LEFT, opener.open(manga.id).use { it.direction })

        val scope = CoroutineScope(Job() + Dispatchers.Main)
        val recorder = ReadingRecorder(scope, database.library(), database.reading())
        withContext(Dispatchers.Main) {
            val reader = ReaderViewModel(manga.id, opener, database.library(), database.reading(), recorder, {}, SavedStateHandle())
            reader.state.first { it is ReaderState.Ready }
            assertEquals(ReadingDirection.RIGHT_TO_LEFT, reader.direction.value)
            reader.setDirection(ReadingDirection.LEFT_TO_RIGHT)
        }
        while (database.library().direction(manga.id) == null) delay(10)
        // Reading the file again must not bring back what the user has changed.
        LibraryScanner(database.library(), indexer, File(directory, "tmp")).scan(folder.apply { put("2", "b.CBZ", files.getValue("2").second, modifiedAt = 5) })
        assertEquals("The user goes first", ReadingDirection.LEFT_TO_RIGHT, opener.open(manga.id).use { it.direction })
        scope.cancel()
    }

    @Test fun theChosenEncodingOfATextIsUsed() = runBlocking {
        settings.setFolder("folder")
        folder.put("1", "a.txt", "Из города выехала бричка.\n".repeat(200))
        LibraryScanner(database.library(), indexer, File(directory, "tmp")).scan(folder)
        val id = database.library().books().first().single().id
        assertTrue("Из города" in opener.open(id).use { it.content.parts[0].html })
        database.library().saveEncoding(BookEncodingEntity(id, TextEncoding.WINDOWS_1251))
        assertFalse("Из города" in opener.open(id).use { it.content.parts[0].html })
        database.library().removeEncoding(id)
        assertTrue("Из города" in opener.open(id).use { it.content.parts[0].html })
    }

    @Test fun anOpenedBookOpensAgainWithoutTheFolder() = runBlocking {
        val id = addBook()
        opener.open(id).close()
        allowed = false
        folder.files.clear()
        assertEquals(5, opener.open(id).content.length)
    }

    @Test fun aReplacedFileIsNotOpenedAsTheOldBook() {
        val id = addBook()
        folder.put("1", "a.fb2", book("Another text"))
        assertThrows(BookChangedException::class.java) { runBlocking { opener.open(id) } }
        // The wrong copy must not be left for the next time.
        assertThrows(BookChangedException::class.java) { runBlocking { opener.open(id) } }
    }

    private fun books() = runBlocking { database.library().books().first() }

    @Test fun aBookFromAnotherAppStaysAfterTheOriginalIsGone() = runBlocking {
        val id = own.add("Some name.fb2") { book("Text").byteInputStream() }
        assertEquals(id, own.add("Another name") { book("Text").byteInputStream() })
        assertTrue(books().single().own)
        assertTrue(opener.isAvailable(id))
        assertEquals(5, opener.open(id).content.length)
        // A scan of the user's folder knows nothing about it and must leave it alone.
        settings.setFolder("folder")
        LibraryScanner(database.library(), indexer, File(directory, "tmp")).scan(folder)
        own.tidy()
        assertEquals(id, books().single().id)
        own.remove(id)
        assertEquals(emptyList<Any>(), books())
        assertEquals(emptyList<String>(), File(directory, "own").list()!!.toList())
        assertFalse(opener.isAvailable(id))
    }

    @Test fun aBookFromTheFolderIsNotCopiedAgain() = runBlocking {
        val id = addBook()
        assertEquals(id, own.add("a.fb2") { book("Text").byteInputStream() })
        assertFalse(books().single().own)
        // Without access to the folder a copy is the only way to open it.
        allowed = false
        assertFalse(opener.isAvailable(id))
        assertEquals(id, own.add("a.fb2") { book("Text").byteInputStream() })
        assertTrue(opener.isAvailable(id))
        // Later the folder is enough again, and the copy goes away.
        allowed = true
        own.tidy()
        assertFalse(books().single().own)
        assertEquals(5, opener.open(id).content.length)
    }

    @Test fun aFileThatIsNotABookLeavesNothingBehind() {
        assertThrows(BookException::class.java) { runBlocking { own.add("photo.jpg") { "not a book".byteInputStream() } } }
        assertThrows(BookException::class.java) { runBlocking { own.add("bad.fb2") { "<FictionBook <<<".byteInputStream() } } }
        assertThrows(IOException::class.java) { runBlocking { own.add("a.fb2") { throw IOException("No access") } } }
        assertEquals(emptyList<Any>(), books())
        assertEquals(emptyList<String>(), File(directory, "own").list()!!.toList())
    }

    @Test fun afterARestoreMissingCopiesAreForgottenButNotTheHistory() = runBlocking {
        val id = own.add("a.fb2") { book("Text").byteInputStream() }
        database.reading().savePosition(io.github.granuch.tomesmith.data.ReadingPositionEntity(id, 3, 4, 1))
        File(directory, "own").deleteRecursively()
        own.tidy()
        assertEquals(emptyList<Any>(), books())
        assertEquals(id, own.add("a.fb2") { book("Text").byteInputStream() })
        assertEquals(3, database.reading().position(id)?.charOffset)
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
        withContext(Dispatchers.Main) { for (i in 0 until 20) recorder.pageShown(id, Page(i * 10, i * 10 + 10), i * 10, 300, true) }
        job.children.toList().joinAll()
        assertEquals(190, database.reading().position(id)?.charOffset)
        assertEquals(BookStatus.READING, database.library().book(id)?.status)
        assertEquals(id, database.reading().lastBook())
        withContext(Dispatchers.Main) { recorder.pageShown(id, Page(290, 300), 290, 300, true) }
        job.children.toList().joinAll()
        assertEquals(BookStatus.FINISHED, database.library().book(id)?.status)
        assertNull(database.reading().lastBook())
    }

    @Test fun lookingAtAQuoteDoesNotMoveThePlace() = runBlocking {
        val id = addBook()
        val job = Job()
        val recorder = ReadingRecorder(CoroutineScope(Dispatchers.Main + job), database.library(), database.reading())
        val content = opener.open(id).also { it.close() }.content
        val end = content.length - 1
        lateinit var model: ReaderViewModel
        fun open(visited: Int?) = ReaderViewModel(id, opener, database.library(), database.reading(), recorder, {}, SavedStateHandle(), visited)
        suspend fun show(page: Page, turned: Boolean): Int? {
            withContext(Dispatchers.Main) {
                model.state.first { it is ReaderState.Ready }
                model.onPage(page, turned)
            }
            job.children.toList().joinAll()
            return database.reading().position(id)?.charOffset
        }
        database.reading().savePosition(ReadingPositionEntity(id, 3, content.length, 1))
        withContext(Dispatchers.Main) { model = open(visited = end) }
        assertEquals("Only a look", 3, show(Page(end - 1, end), turned = false))
        assertEquals(end to 3, model.place.value.let { it.offset to it.returnTo })
        assertEquals(BookStatus.PLANNED, database.library().book(id)?.status)
        assertEquals("Reading on from there is reading", end, show(Page(end, content.length), turned = true))
        withContext(Dispatchers.Main) { model = open(visited = null) }
        assertEquals(end, show(Page(end - 1, content.length), turned = false))
    }

    @Test fun readingTimeIsSavedOnceForAnInterruptedPage() = runBlocking {
        val id = addBook()
        val job = Job()
        var time = 900_000L * 1_000
        val recorder = ReadingRecorder(CoroutineScope(Dispatchers.Main + job), database.library(), database.reading(), { time }, { time })
        withContext(Dispatchers.Main) {
            recorder.resumed()
            recorder.pageShown(id, Page(0, 10), 0, 300, true)
            time += 10_000
            recorder.paused()
            time += 10_000
            recorder.resumed()
            time += 5_000
            recorder.pageShown(id, Page(10, 20), 10, 300, true)
            time += 1_000
            recorder.pageShown(id, Page(20, 30), 20, 300, true)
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
