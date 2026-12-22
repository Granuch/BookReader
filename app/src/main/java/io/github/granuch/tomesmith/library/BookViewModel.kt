package io.github.granuch.tomesmith.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.TextEncoding
import io.github.granuch.tomesmith.book.folded
import io.github.granuch.tomesmith.book.sortNameOf
import io.github.granuch.tomesmith.data.BookEncodingEntity
import io.github.granuch.tomesmith.data.BookEntity
import io.github.granuch.tomesmith.data.BookFileEntity
import io.github.granuch.tomesmith.data.BookRemover
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.NotesDao
import io.github.granuch.tomesmith.data.Removal
import io.github.granuch.tomesmith.data.ShelfBookEntity
import io.github.granuch.tomesmith.data.ShelfEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class RemovalProblem { PERMISSION, OTHER_FOLDER, FAILED }

/** Everything the page of one book shows. [stored] is what the file says. */
data class BookDetails(val book: LibraryBook, val stored: BookEntity, val files: List<BookFileEntity>, val shelves: List<ShelfEntity>, val encoding: TextEncoding?, val quotes: Int = 0)

class BookViewModel(private val bookId: Long, private val library: LibraryDao, notes: NotesDao, private val remover: BookRemover) : ViewModel() {
    /** Why the book is still there after the user wanted to delete it. */
    private val _problem = MutableStateFlow<RemovalProblem?>(null)
    val problem: StateFlow<RemovalProblem?> = _problem.asStateFlow()

    /** Null until the data has arrived from the disk. */
    val state: StateFlow<BookDetails?> = combine(
        library.shownBook(bookId), library.bookChanges(bookId), library.fileChanges(bookId), library.shelves(), library.encodingChanges(bookId),
    ) { book, stored, files, shelves, encoding ->
        if (book == null || stored == null) null else BookDetails(book, stored, files, shelves.sortedBy { folded(it.name) }, encoding)
    }.combine(notes.quotes(bookId)) { details, quotes -> details?.copy(quotes = quotes.size) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setStatus(status: BookStatus) {
        viewModelScope.launch { library.setStatus(bookId, status) }
    }

    fun setShelf(shelfId: Long, on: Boolean) {
        viewModelScope.launch { if (on) library.putOnShelf(ShelfBookEntity(shelfId, bookId)) else library.takeFromShelf(shelfId, bookId) }
    }

    /** Null lets the app find the encoding out. */
    fun setEncoding(encoding: TextEncoding?) {
        viewModelScope.launch { if (encoding == null) library.removeEncoding(bookId) else library.saveEncoding(BookEncodingEntity(bookId, encoding)) }
    }

    fun remove(onRemoved: () -> Unit) {
        viewModelScope.launch {
            when (remover.remove(bookId)) {
                Removal.DONE -> onRemoved()
                Removal.NEEDS_PERMISSION -> _problem.value = RemovalProblem.PERMISSION
                Removal.FAILED -> _problem.value = RemovalProblem.FAILED
            }
        }
    }

    /** The user has chosen [folder] once more, to allow deleting in it. */
    fun allowAndRemove(folder: String, onRemoved: () -> Unit) {
        _problem.value = null
        viewModelScope.launch { if (remover.allow(folder)) remove(onRemoved) else _problem.value = RemovalProblem.OTHER_FOLDER }
    }

    fun closeProblem() {
        _problem.value = null
    }
}

/** What the form begins with, and what the file says. */
data class BookForm(val current: BookFields, val file: BookFields)

class CorrectionViewModel(private val bookId: Long, private val library: LibraryDao) : ViewModel() {
    private val _form = MutableStateFlow<BookForm?>(null)
    val form: StateFlow<BookForm?> = _form.asStateFlow()

    init {
        viewModelScope.launch {
            library.fileMetadata(bookId)?.let { _form.value = BookForm(it.fields(library.correction(bookId)), it.fields()) }
        }
    }

    fun save(entered: BookFields, onSaved: () -> Unit) {
        viewModelScope.launch {
            // A scan may have changed the book since the form was opened.
            val file = library.fileMetadata(bookId) ?: return@launch
            // Files know better which part of a name is the family name.
            val known = entered.authors.lines().firstOrNull { it.isNotBlank() }?.trim()?.let { library.sortName(it) }
            val correction = file.correction(bookId, entered) { known ?: sortNameOf(it) }
            if (correction == null) library.removeCorrection(bookId) else library.saveCorrection(correction)
            onSaved()
        }
    }
}
