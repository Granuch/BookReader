package io.github.granuch.tomesmith.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.folded
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.NotesDao
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.data.QuoteEntity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The quotes of one book in their order. [here] is false when its file is gone and it cannot be opened. */
data class BookQuotes(val book: LibraryBook, val quotes: List<QuoteEntity>, val here: Boolean)

/** The book with the newest quote comes first. [quotes] are in the order of the text. */
fun quotesByBook(quotes: List<QuoteEntity>, books: List<LibraryBook>, here: Set<Long>): List<BookQuotes> {
    val known = books.associateBy { it.id }
    return quotes.groupBy { it.bookId }.mapNotNull { (id, list) -> known[id]?.let { BookQuotes(it, list, id in here) } }
        .sortedByDescending { group -> group.quotes.maxOf { it.createdAt } }
}

/**
 * The quotes of one [color], or of all when it is null, that have every word of [query] in their text, in the note,
 * or in the title and the authors of the book. A book without such quotes is left out.
 */
fun List<BookQuotes>.only(color: QuoteColor?, query: String = ""): List<BookQuotes> {
    val words = folded(query).split(' ').filter { it.isNotEmpty() }
    return map { group ->
        val book = folded("${group.book.title} ${group.book.authors.orEmpty()}")
        group.copy(
            quotes = group.quotes.filter { quote ->
                if (color != null && quote.color != color) return@filter false
                val text by lazy { folded("${quote.text} ${quote.note.orEmpty()}") }
                words.all { it in book || it in text }
            },
        )
    }.filter { it.quotes.isNotEmpty() }
}

/** All quotes of a book as plain text, for other apps. */
fun quotesAsText(group: BookQuotes, noteLabel: String): String = buildString {
    append(listOfNotNull(group.book.authors, group.book.title).joinToString(", "))
    for (quote in group.quotes) {
        append("\n\n\u201C").append(quote.text).append('\u201D')
        quote.note?.let { append("\n").append(noteLabel).append(": ").append(it) }
    }
}

/** The quotes of all books, or only of [bookId]. */
class QuotesViewModel(private val bookId: Long?, library: LibraryDao, private val notes: NotesDao) : ViewModel() {
    /** Null until the data has arrived. */
    val state: StateFlow<List<BookQuotes>?> = combine(notes.allQuotes(), library.quotedBooks(), library.books()) { quotes, quoted, books ->
        quotesByBook(quotes.filter { bookId == null || it.bookId == bookId }, quoted, books.mapTo(HashSet()) { it.id })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun remove(id: Long) {
        viewModelScope.launch { notes.removeQuote(id) }
    }
}
