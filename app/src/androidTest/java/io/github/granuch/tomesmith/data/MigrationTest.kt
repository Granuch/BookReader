package io.github.granuch.tomesmith.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.ReadingDirection
import io.github.granuch.tomesmith.book.TextEncoding
import io.github.granuch.tomesmith.settings.BookText
import io.github.granuch.tomesmith.settings.PageRotation
import io.github.granuch.tomesmith.settings.PageTheme
import io.github.granuch.tomesmith.settings.TextFont
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** An update of the app must not lose anything. Room itself compares the result with the current schema. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "migration-test-${System.nanoTime()}").apply { mkdirs() }

    @After fun clean() {
        directory.deleteRecursively()
    }

    @Test fun theFirstVersionKeepsEverythingAndLearnsCorrections() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 1)
        val database = AppDatabase.open(context, file.path)
        OldDatabase.check(database)
        database.library().saveCorrection(BookCorrectionEntity(7, title = "Степь. История одной поездки"))
        assertEquals("Степь. История одной поездки", database.library().books().first().single().title)
        database.close()
    }

    @Test fun theFifteenthVersionKeepsTheQuotesAndLearnsTheirColors() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 15)
        val database = AppDatabase.open(context, file.path)
        val library = database.library()
        assertEquals(BookTextEntity(7, BookText(size = 25)), library.bookText(7))
        val old = listOf(QuoteEntity(4, 7, 120, 126, "Бричка", "Чья она?", 14), QuoteEntity(6, 7, 130, 131, "Степь", null, 16, startLetter = 2, endLetter = 7))
        assertEquals("All quotes of before are blue", old.map { it.copy(color = QuoteColor.BLUE) }, database.notes().quotes(7).first())
        database.notes().setColor(4, QuoteColor.YELLOW)
        assertEquals(listOf(old[0].copy(color = QuoteColor.YELLOW), old[1]), database.notes().quotes(7).first())
        library.removeFavorite(7)
        library.removeOwnCover(7)
        library.removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun theFourteenthVersionKeepsTheDaysAndLearnsTheLookOfABook() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 14)
        val database = AppDatabase.open(context, file.path)
        val library = database.library()
        assertEquals(listOf(BookFinishEntity(1, 8, 2500, "UTC")), database.reading().finishes().first())
        assertEquals("Every book looks like before", null, library.bookText(7))
        val look = BookText(font = TextFont.PT_SANS, size = 25, justify = false, theme = PageTheme.BLACK, rotation = PageRotation.SIDEWAYS)
        library.saveBookText(BookTextEntity(7, look))
        assertEquals(BookTextEntity(7, look), library.bookText(7))
        // Nothing was changed yet, but changes are meant for this book.
        library.saveBookText(BookTextEntity(8, BookText()))
        library.inherit(from = 7, to = 8)
        assertEquals("What a book has already is not replaced", BookTextEntity(8, BookText()), library.bookText(8))
        library.removeBookText(8)
        library.inherit(from = 7, to = 8)
        assertEquals("A new version of the book takes it over", BookTextEntity(8, look), library.bookText(8))
        library.removeFavorite(7)
        library.removeOwnCover(7)
        library.removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun theThirteenthVersionKeepsNamesAndLearnsWhenBooksWereFinished() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 13)
        val database = AppDatabase.open(context, file.path)
        val library = database.library()
        assertEquals(listOf(BookNamesEntity(7, "егору 40")), library.names())
        assertEquals(listOf(BookFinishEntity(1, 8, 2000, "UTC")), database.reading().finishes().first())
        library.removeFavorite(7)
        library.removeOwnCover(7)
        library.removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun onlyTheEndOfAFinishedBookBecomesADay() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 13)
        BundledSQLiteDriver().open(file.path).use { old ->
            // A book that is still being read, although its end was looked at.
            old.execSQL("INSERT INTO page_visit (id, sessionId, openedAt, shownMs, countedMs, startOffset, endOffset) VALUES (3, 1, 1500, 9000, 9000, 450, 500)")
            // The end of the finished one was leafed through before, shown again later, and one page was in the middle.
            old.execSQL("INSERT INTO page_visit (id, sessionId, openedAt, shownMs, countedMs, startOffset, endOffset) VALUES (4, 2, 1000, 500, 0, 30, 60)")
            old.execSQL("INSERT INTO page_visit (id, sessionId, openedAt, shownMs, countedMs, startOffset, endOffset) VALUES (5, 2, 1100, 5000, 5000, 0, 30)")
            old.execSQL("INSERT INTO page_visit (id, sessionId, openedAt, shownMs, countedMs, startOffset, endOffset) VALUES (6, 2, 9000, 5000, 5000, 30, 60)")
        }
        val database = AppDatabase.open(context, file.path)
        assertEquals(listOf(BookFinishEntity(1, 8, 2000, "UTC")), database.reading().finishes().first())
        database.close()
    }

    @Test fun theTwelfthVersionKeepsWhatStaysAsItIsAndLearnsNames() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 12)
        val database = AppDatabase.open(context, file.path)
        val library = database.library()
        assertEquals(listOf(8L), library.leftAsIs().first())
        assertEquals("Другое", library.correction(7)?.annotation)
        library.saveNames(BookNamesEntity(7, "егору 40"))
        assertEquals(listOf(BookNamesEntity(7, "егору 40")), library.names())
        library.removeFavorite(7)
        library.removeOwnCover(7)
        library.removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun theEleventhVersionKeepsAnnotationsAndLearnsWhatStaysAsItIs() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 11)
        val database = AppDatabase.open(context, file.path)
        val library = database.library()
        assertEquals(BookCorrectionEntity(7, title = "Исправлено", annotation = "Другое"), library.correction(7))
        assertEquals(emptyList<Long>(), library.leftAsIs().first())
        library.leaveAsIs(7)
        library.inherit(from = 7, to = 8)
        assertEquals("A new version of the book takes it over", listOf(7L, 8L), library.leftAsIs().first().sorted())
        library.removeFavorite(7)
        library.removeOwnCover(7)
        library.removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun theTenthVersionKeepsFavoritesAndCoversAndLearnsAnnotations() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 10)
        val database = AppDatabase.open(context, file.path)
        val library = database.library()
        assertEquals(true to "own-b.webp", library.shownBook(7).first()!!.let { it.favorite to it.coverFile })
        assertEquals(listOf<Byte>(1, 2), library.ownPicture(7)?.toList())
        assertEquals("The old correction says nothing about it", BookCorrectionEntity(7, title = "Исправлено"), library.correction(7))
        assertEquals("О поездке", library.annotationChanges(7).first())
        library.saveCorrection(BookCorrectionEntity(7, annotation = "Другое"))
        assertEquals("Другое", library.annotationChanges(7).first())
        library.saveCorrection(BookCorrectionEntity(7, annotation = ""))
        assertEquals(null, library.annotationChanges(7).first())
        library.removeFavorite(7)
        library.removeOwnCover(7)
        library.removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun theNinthVersionKeepsTheQuotesOnPagesAndLearnsFavorites() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 9)
        val database = AppDatabase.open(context, file.path)
        assertEquals(QuoteEntity(6, 7, 130, 131, "Степь", null, 16, startLetter = 2, endLetter = 7), database.notes().quotes(7).first().last())
        assertEquals(false, database.library().shownBook(7).first()!!.favorite)
        database.library().addFavorite(7)
        database.library().saveOwnCover(OwnCoverEntity(7, "own-a.webp", byteArrayOf(1, 2)))
        assertEquals(true to "own-a.webp", database.library().shownBook(7).first()!!.let { it.favorite to it.coverFile })
        database.library().removeFavorite(7)
        database.library().removeOwnCover(7)
        database.library().removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun theEighthVersionKeepsTheDirectionsAndLearnsQuotesOnPages() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 8)
        val database = AppDatabase.open(context, file.path)
        assertEquals(ReadingDirection.RIGHT_TO_LEFT, database.library().direction(7))
        val old = QuoteEntity(4, 7, 120, 126, "Бричка", "Чья она?", 14)
        assertEquals("An old quote has no letters of a page", listOf(old), database.notes().quotes(7).first())
        // The same words marked once more are still the same quote.
        database.notes().save(old.copy(id = 0, note = null))
        val onPage = QuoteEntity(5, 7, 130, 131, "Бричка", null, 15, startLetter = 40, endLetter = 46)
        database.notes().save(onPage)
        assertEquals(listOf(old, onPage), database.notes().quotes(7).first())
        database.library().removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun theSeventhVersionKeepsTheQuotesAndLearnsDirections() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 7)
        val database = AppDatabase.open(context, file.path)
        assertEquals(listOf(QuoteEntity(4, 7, 120, 126, "Бричка", "Чья она?", 14)), database.notes().quotes(7).first())
        assertEquals(listOf(BookmarkEntity(3, 7, 120, "Бричка", 13)), database.notes().bookmarks(7).first())
        assertEquals(null, database.library().direction(7))
        database.library().saveDirection(BookDirectionEntity(7, ReadingDirection.RIGHT_TO_LEFT))
        assertEquals(ReadingDirection.RIGHT_TO_LEFT, database.library().direction(7))
        database.library().removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun theSixthVersionKeepsTheBookmarksAndLearnsQuotes() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 6)
        val database = AppDatabase.open(context, file.path)
        assertEquals(listOf(BookmarkEntity(3, 7, 120, "Бричка", 13)), database.notes().bookmarks(7).first())
        val quote = QuoteEntity(1, 7, 120, 126, "Бричка", "Чья она?", 14)
        database.notes().save(quote)
        assertEquals(listOf(quote), database.notes().quotes(7).first())
        database.library().removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun theFifthVersionKeepsTheKeptVersionsAndLearnsBookmarks() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 5)
        val database = AppDatabase.open(context, file.path)
        assertEquals(listOf(true), database.library().versionFacts().first().map { it.kept })
        val bookmark = BookmarkEntity(1, 7, 120, "Бричка", 13)
        database.notes().add(bookmark)
        assertEquals(listOf(bookmark), database.notes().bookmarks(7).first())
        database.library().removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun theFourthVersionKeepsTheEncodingsAndLearnsVersions() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 4)
        val database = AppDatabase.open(context, file.path)
        assertEquals(TextEncoding.KOI8, database.library().encoding(7))
        database.library().keepVersions(listOf(VersionKeptEntity(7)))
        assertEquals(listOf(true), database.library().versionFacts().first().map { it.kept })
        assertEquals("Every file is read once more to find its number", listOf(7L, 8L), database.library().booksWithOldMetadata(BookIndexer.METADATA_VERSION))
        database.library().removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun theThirdVersionKeepsTheShelvesAndLearnsEncodings() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 3)
        val database = AppDatabase.open(context, file.path)
        assertEquals(listOf(ShelfEntity(5, "Дача")), database.library().shelves().first())
        database.library().saveEncoding(BookEncodingEntity(7, TextEncoding.KOI8))
        assertEquals(TextEncoding.KOI8, database.library().encoding(7))
        database.library().removeCorrection(7)
        OldDatabase.check(database, shelves = "5")
        database.close()
    }

    @Test fun theSecondVersionKeepsTheCorrectionsAndLearnsShelves() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 2)
        val database = AppDatabase.open(context, file.path)
        assertEquals(BookCorrectionEntity(7, title = "Исправлено"), database.library().correction(7))
        val shelf = database.library().saveShelf(null, "Дача", listOf(7), setOf(7))
        assertEquals(true, database.library().books().first().single().isOn(shelf))
        database.library().removeCorrection(7)
        OldDatabase.check(database, shelves = shelf.toString())
        database.close()
    }
}
