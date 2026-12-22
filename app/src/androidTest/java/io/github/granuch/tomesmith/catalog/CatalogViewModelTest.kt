package io.github.granuch.tomesmith.catalog

import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.BookClues
import java.io.IOException
import java.util.Collections
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What leaves the phone, and when. */
@RunWith(AndroidJUnit4::class)
class CatalogViewModelTest {
    private val asked = Collections.synchronizedList(ArrayList<Pair<String?, String?>>())
    private val fetch: Fetch = { address, _, _ ->
        val uri = address.toUri()
        asked += uri.host to (uri.getQueryParameter("q") ?: uri.getQueryParameter("isbn") ?: uri.getQueryParameter("title"))
        (if (uri.host == "openlibrary.org") """{"docs":[]}""" else """{"items":[{"volumeInfo":{"title":"Степь"}}]}""").toByteArray()
    }
    private val clues = BookClues("Степь", "А. П. Чехов", "9780141439518", listOf("one two", "three four"))

    private fun main(action: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(action)

    private fun CatalogViewModel.found(action: CatalogViewModel.() -> Unit): CatalogState.Found {
        main { action() }
        return runBlocking { withTimeout(10_000) { state.first { it is CatalogState.Found } as CatalogState.Found } }
    }

    @Test fun lookingIntoTheBookSendsNothing() = runBlocking {
        val model = CatalogViewModel(flowOf("key"), { clues }, fetch)
        main { model.lookInside() }
        assertEquals(clues, withTimeout(10_000) { model.clues.first { it != null } })
        assertEquals(emptyList<Any>(), asked)
    }

    @Test fun aBookThatCannotBeReadHasNoClues() = runBlocking {
        val model = CatalogViewModel(flowOf(null), { throw IOException("No file") }, fetch)
        main { model.lookInside() }
        assertEquals(BookClues(), withTimeout(10_000) { model.clues.first { it != null } })
    }

    @Test fun wordsFromTheTextGoOnlyToGoogle() {
        val found = CatalogViewModel(flowOf("key"), { clues }, fetch).found { searchText(listOf("one two", " ", "three four", "one two")) }
        assertEquals(setOf("www.googleapis.com" to "\"one two\"", "www.googleapis.com" to "\"three four\""), asked.toSet())
        assertEquals("Nothing is asked twice", 2, asked.size)
        assertEquals(listOf("Степь"), found.books.map { it.title })
        asked.clear()
        assertTrue(CatalogViewModel(flowOf(null), { clues }, fetch).found { searchText(listOf("one two")) }.books.isEmpty())
        assertEquals("Without a key they stay on the phone", 0, asked.size)
    }

    @Test fun theNumberIsAskedForWithoutItsHyphens() {
        CatalogViewModel(flowOf(null), { clues }, fetch).found { search("Степь", "", "978-0-14-143951-8") }
        assertEquals(setOf<Pair<String?, String?>>("openlibrary.org" to "9780141439518", "openlibrary.org" to "Степь"), asked.toSet())
    }
}
