package io.github.granuch.tomesmith.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.isPlaceholder
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.LibraryDao
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Books whose title or author is not known, by title. A comic often has no author, and nothing inside of it could tell. */
fun withoutData(books: List<LibraryBook>, leftAsIs: Collection<Long>): List<LibraryBook> =
    books.filter { it.format != BookFormat.CBZ && it.id !in leftAsIs && (it.authors.isNullOrBlank() || isPlaceholder(it.title)) }.sortedBy { it.title.lowercase() }

/** [position] is behind the last one of the [books] when all of them were shown. */
data class Review(val books: List<Long>, val position: Int) {
    val current: Long? get() = books.getOrNull(position)
}

/** Goes through the books without data one after another. The list is made once, so that it does not change on the way. */
class ReviewViewModel(private val library: LibraryDao, private val saved: SavedStateHandle) : ViewModel() {
    /** Null until the list is there. */
    private val _state = MutableStateFlow<Review?>(null)
    val state: StateFlow<Review?> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val books = saved.get<LongArray>(BOOKS)?.toList() ?: withoutData(library.books().first(), library.leftAsIs().first()).map { it.id }.also { saved[BOOKS] = it.toLongArray() }
            _state.value = Review(books, saved[POSITION] ?: 0)
        }
    }

    /** From [book] to the one after it. A second tap that was meant for the same book changes nothing. */
    fun next(book: Long) {
        val now = _state.value?.takeIf { it.current == book } ?: return
        saved[POSITION] = now.position + 1
        _state.value = now.copy(position = now.position + 1)
    }

    /** The book is not offered again. */
    fun leaveAsIs(book: Long) {
        viewModelScope.launch { library.leaveAsIs(book) }
        next(book)
    }

    private companion object {
        const val BOOKS = "books"
        const val POSITION = "position"
    }
}
