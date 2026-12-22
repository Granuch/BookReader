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
}
