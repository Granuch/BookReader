package io.github.granuch.tomesmith.library

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.Author
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.BookMetadata
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BookEntity
import io.github.granuch.tomesmith.data.BookFileEntity
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReviewViewModelTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "review-test-${System.nanoTime()}").apply { mkdirs() }
    private val database = AppDatabase.open(context, File(directory, "library.db").path)
    private val library = database.library()

    @After fun close() {
        database.close()
        directory.deleteRecursively()
    }

    private suspend fun add(title: String, author: String? = null): Long = library.saveBook(
        BookEntity(contentHash = title, format = BookFormat.FB2, title = title, language = null, annotation = null, seriesId = null, seriesNumber = null, coverFile = null, addedAt = 0, metadataVersion = 1),
        BookMetadata(title, listOfNotNull(author?.let { Author(it, it) }), null, emptyList(), null, null, null),
        BookFileEntity(title, null, title, "", 1, 1, null),
    )

    private fun main(action: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(action)

    private suspend fun ReviewViewModel.now(): Review = withTimeout(10_000) { state.first { it != null }!! }

    @Test fun goesThroughTheBooksAndRemembersWhatStays() = runBlocking {
        val (a, b, c) = listOf(add("A"), add("B"), add("C"))
        add("D", "Somebody")
        val saved = SavedStateHandle()
        val model = ReviewViewModel(library, saved)
        assertEquals(Review(listOf(a, b, c), 0), model.now())
        main { model.leaveAsIs(a) }
        main { model.next(b); model.next(b) }
        assertEquals("Two quick taps are one", c, model.now().current)
        withTimeout(10_000) { library.leftAsIs().first { it == listOf(a) } }
        assertEquals("Android may have ended the app in between", c, ReviewViewModel(library, saved).now().current)
        main { model.next(c) }
        assertEquals(null, model.now().current)
        assertEquals("A new start leaves out what stays as it is", listOf(b, c), ReviewViewModel(library, SavedStateHandle()).now().books)
    }
}
