package io.github.granuch.tomesmith.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.BookText
import io.github.granuch.tomesmith.data.BookmarkEntity
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.NotesDao
import io.github.granuch.tomesmith.data.QuoteEntity
import io.github.granuch.tomesmith.settings.SettingsStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the user has left in the open book. [author] goes with a shared quote; [lookUpApp] was used last. */
data class BookNotes(
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val quotes: List<QuoteEntity> = emptyList(),
    val author: String? = null,
    val lookUpApp: String? = null,
)

interface NoteActions {
    /** Puts a bookmark on [page] or takes it away. [text] is null for a book without text. */
    fun toggleBookmark(page: Page, text: BookText?)

    fun removeBookmark(id: Long)

    fun saveQuote(range: TextRange, text: BookText, note: String?)

    /** An empty note is the same as none. */
    fun setNote(id: Long, note: String)

    fun removeQuote(id: Long)

    fun usedToLookUp(app: String)
}

class NotesViewModel(private val bookId: Long, private val notes: NotesDao, library: LibraryDao, private val settings: SettingsStore) : ViewModel(), NoteActions {
    val state: StateFlow<BookNotes> = combine(notes.bookmarks(bookId), notes.quotes(bookId), library.shownBook(bookId), settings.lookUpApp) { bookmarks, quotes, book, app ->
        BookNotes(bookmarks, quotes, book?.authors, app)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookNotes())

    override fun toggleBookmark(page: Page, text: BookText?) {
        viewModelScope.launch {
            notes.toggle(BookmarkEntity(bookId = bookId, charOffset = page.start, excerpt = text?.excerpt(page.start).orEmpty(), createdAt = System.currentTimeMillis()), page.end)
        }
    }

    override fun removeBookmark(id: Long) {
        viewModelScope.launch { notes.removeBookmark(id) }
    }

    override fun saveQuote(range: TextRange, text: BookText, note: String?) {
        viewModelScope.launch {
            val words = text.text(range.start, range.end).trim()
            // A selected picture has no words to keep.
            if (words.isNotEmpty()) notes.save(QuoteEntity(bookId = bookId, startOffset = range.start, endOffset = range.end, text = words, note = note?.trim()?.ifEmpty { null }, createdAt = System.currentTimeMillis()))
        }
    }

    override fun setNote(id: Long, note: String) {
        viewModelScope.launch { notes.setNote(id, note.trim().ifEmpty { null }) }
    }

    override fun removeQuote(id: Long) {
        viewModelScope.launch { notes.removeQuote(id) }
    }

    override fun usedToLookUp(app: String) {
        viewModelScope.launch { settings.setLookUpApp(app) }
    }
}

/** Whether [page] has a bookmark. */
fun hasBookmark(bookmarks: List<BookmarkEntity>, page: Page?): Boolean = page != null && bookmarks.any { it.charOffset >= page.start && it.charOffset < page.end }

/** The words of a quote in the form in which they are sent to others. */
fun sharedQuote(words: String, title: String, author: String?): String = "\u201C$words\u201D\n\n" + listOfNotNull(author, title).joinToString(", ")
