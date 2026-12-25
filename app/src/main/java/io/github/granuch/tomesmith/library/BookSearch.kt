package io.github.granuch.tomesmith.library

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.SearchHit
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.reader.BookOpener
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/** The places in one book. [complete] is false when there are more of them. */
class FoundInBook(val book: LibraryBook, val hits: List<SearchHit>, val complete: Boolean)

/**
 * How far a search is: [done] of [total] books. [skipped] is the number of those where nobody can tell whether they
 * have the words: comics, scans, books with a password, and files that cannot be read.
 */
class BookSearchState(val query: String, val found: List<FoundInBook>, val done: Int, val total: Int, val skipped: Int) {
    val running: Boolean get() = done < total
    val places: Int get() = found.sumOf { it.hits.size }
}

/** Searches in the text of every book on the phone, beginning with the one that was read last. */
class BookSearch(private val library: LibraryDao, private val opener: BookOpener) {
    fun find(query: String): Flow<BookSearchState> = flow {
        val books = library.books().first()
        val found = ArrayList<FoundInBook>()
        var skipped = 0
        emit(BookSearchState(query, emptyList(), 0, books.size, 0))
        books.forEachIndexed { i, book ->
            val result = if (book.format == BookFormat.CBZ) null else try {
                opener.find(book.id, query, PER_BOOK)
            } catch (e: IOException) {
                Log.w("BookSearch", "A book cannot be searched", e)
                null
            }
            if (result == null) skipped++ else if (result.hits.isNotEmpty()) found += FoundInBook(book, result.hits, result.complete)
            emit(BookSearchState(query, found.toList(), i + 1, books.size, skipped))
        }
    }

    private companion object {
        /** Nobody looks through more, and a common word would fill the memory. */
        const val PER_BOOK = 100
    }
}

/** What was found stays while a book is open, so that Back leads to the same list. */
@OptIn(ExperimentalCoroutinesApi::class)
class BookSearchViewModel(first: String, private val search: BookSearch, private val saved: SavedStateHandle) : ViewModel() {
    val query: StateFlow<String> = saved.getStateFlow(QUERY, first.trim())

    /** Null while there is nothing to look for. */
    val state: StateFlow<BookSearchState?> = query.flatMapLatest { if (it.length < SHORTEST) flowOf(null) else search.find(it) }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    fun find(words: String) {
        saved[QUERY] = words.trim()
    }

    private companion object {
        const val QUERY = "query"

        /** A single letter is in every book. */
        const val SHORTEST = 2
    }
}
