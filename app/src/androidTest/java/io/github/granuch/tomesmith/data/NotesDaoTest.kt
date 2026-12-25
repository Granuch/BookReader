package io.github.granuch.tomesmith.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotesDaoTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "notes-test-${System.nanoTime()}").apply { mkdirs() }

    // Has the books 7 and 8.
    private val database = File(directory, "library.db").let { file ->
        OldDatabase.create(file, version = 5)
        AppDatabase.open(context, file.path)
    }
    private val notes = database.notes()

    @After fun close() {
        database.close()
        directory.deleteRecursively()
    }

    private fun bookmark(offset: Int, book: Long = 7) = BookmarkEntity(bookId = book, charOffset = offset, excerpt = "at $offset", createdAt = 1)

    private suspend fun places(book: Long = 7) = notes.bookmarks(book).first().map { it.charOffset }

    @Test fun aSecondTapTakesTheBookmarkAway() = runBlocking {
        notes.toggle(bookmark(200), end = 300)
        notes.toggle(bookmark(100), end = 200)
        notes.toggle(bookmark(100, book = 8), end = 200)
        assertEquals(listOf(100, 200), places())
        notes.toggle(bookmark(100), end = 200)
        assertEquals("The next page and the other book keep theirs", listOf(200) to listOf(100), places() to places(8))
    }

    @Test fun withAnotherFontThePageStillHasItsBookmark() = runBlocking {
        notes.toggle(bookmark(100), end = 200)
        notes.toggle(bookmark(200), end = 300)
        // One large page now holds both.
        notes.toggle(bookmark(50), end = 250)
        assertEquals(emptyList<Int>(), places())
        notes.toggle(bookmark(50), end = 250)
        assertEquals(listOf(50), places())
    }

    private fun quote(note: String?, end: Int = 20) = QuoteEntity(bookId = 7, startOffset = 10, endOffset = end, text = "words", note = note, createdAt = 1)

    @Test fun theSameWordsMakeOneQuoteAndNoNoteIsReplaced() = runBlocking {
        suspend fun all() = notes.quotes(7).first().map { it.endOffset to it.note }
        notes.save(quote(null))
        notes.save(quote(null))
        notes.save(quote(null, end = 30))
        assertEquals(listOf(20 to null, 30 to null), all())
        notes.save(quote("First"))
        assertEquals(listOf(20 to "First", 30 to null), all())
        notes.save(quote("Second"))
        notes.save(quote(null))
        assertEquals(listOf(20 to "First", 20 to "Second", 30 to null), all().sortedBy { "${it.first}${it.second}" })
        val id = notes.quotes(7).first().first { it.note == "First" }.id
        notes.setNote(id, null)
        notes.removeQuote(id)
        assertEquals(listOf(20 to "Second", 30 to null), all())
    }

    @Test fun theLastColorCountsAndTouchesNothingElse() = runBlocking {
        suspend fun all() = notes.quotes(7).first().map { Triple(it.endOffset, it.color, it.note) }
        notes.save(quote("Mine"))
        notes.save(quote(null, end = 30))
        assertEquals(listOf(Triple(20, QuoteColor.BLUE, "Mine"), Triple(30, QuoteColor.BLUE, null)), all())
        notes.save(quote(null).copy(color = QuoteColor.GREEN))
        assertEquals("The same words once more", listOf(Triple(20, QuoteColor.GREEN, "Mine"), Triple(30, QuoteColor.BLUE, null)), all())
        notes.setColor(notes.quotes(7).first().last().id, QuoteColor.RED)
        notes.save(quote("Later", end = 30))
        assertEquals("A note does not change the color", listOf(Triple(20, QuoteColor.GREEN, "Mine"), Triple(30, QuoteColor.RED, "Later")), all())
    }

    @Test fun quotesOnOnePageAreToldApartByTheirLetters() = runBlocking {
        fun onPage(start: Int, note: String? = null) = QuoteEntity(bookId = 7, startOffset = 3, endOffset = 4, text = "words", note = note, createdAt = 1, startLetter = start, endLetter = start + 5)
        for (start in listOf(90, 10, 40, 10)) notes.save(onPage(start))
        notes.save(onPage(40, "Mine"))
        assertEquals("In the order of the page", listOf(10 to null, 40 to "Mine", 90 to null), notes.quotes(7).first().map { it.startLetter to it.note })
        assertEquals(listOf(10, 40, 90), notes.allQuotes().first().map { it.startLetter })
    }
}
