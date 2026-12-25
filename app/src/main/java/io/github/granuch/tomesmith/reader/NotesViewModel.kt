package io.github.granuch.tomesmith.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.BookText
import io.github.granuch.tomesmith.data.BookmarkEntity
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.NotesDao
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.data.QuoteEntity
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.File
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the user has left in the open book. [author], [bookId] and [cover] go with a shared quote; [lookUpApp] was used last. */
data class BookNotes(
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val quotes: List<QuoteEntity> = emptyList(),
    val author: String? = null,
    val lookUpApp: String? = null,
    val bookId: Long = 0,
    val cover: File? = null,
)

/** Where words are: characters of the text, or a page of a PDF and its [letters]. */
data class QuotePlace(val start: Int, val end: Int, val letters: TextRange? = null)

val Selection.place: QuotePlace get() = if (page == null) QuotePlace(range.start, range.end) else QuotePlace(page, page + 1, range)

val QuoteEntity.place: QuotePlace get() = QuotePlace(startOffset, endOffset, if (startLetter == null || endLetter == null) null else TextRange(startLetter, endLetter))

interface NoteActions {
    /** Puts a bookmark on [page] or takes it away. [text] is null for a book without text. */
    fun toggleBookmark(page: Page, text: BookText?)

    fun removeBookmark(id: Long)

    fun saveQuote(place: QuotePlace, words: String, note: String?)

    /** An empty note is the same as none. */
    fun setNote(id: Long, note: String)

    /** New quotes get the same color from now on. */
    fun setColor(id: Long, color: QuoteColor)

    fun removeQuote(id: Long)

    fun usedToLookUp(app: String)
}

class NotesViewModel(private val bookId: Long, private val notes: NotesDao, library: LibraryDao, private val settings: SettingsStore, coverFile: (String) -> File) : ViewModel(), NoteActions {
    val state: StateFlow<BookNotes> = combine(notes.bookmarks(bookId), notes.quotes(bookId), library.shownBook(bookId), settings.lookUpApp) { bookmarks, quotes, book, app ->
        BookNotes(bookmarks, quotes, book?.authors, app, bookId, book?.coverFile?.let(coverFile))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookNotes())

    override fun toggleBookmark(page: Page, text: BookText?) {
        viewModelScope.launch {
            notes.toggle(BookmarkEntity(bookId = bookId, charOffset = page.start, excerpt = text?.excerpt(page.start).orEmpty(), createdAt = System.currentTimeMillis()), page.end)
        }
    }

    override fun removeBookmark(id: Long) {
        viewModelScope.launch { notes.removeBookmark(id) }
    }

    override fun saveQuote(place: QuotePlace, words: String, note: String?) {
        val text = words.trim()
        // A selected picture has no words to keep.
        if (text.isEmpty()) return
        val quote = QuoteEntity(
            bookId = bookId, startOffset = place.start, endOffset = place.end, text = text, note = note?.trim()?.ifEmpty { null },
            createdAt = System.currentTimeMillis(), startLetter = place.letters?.start, endLetter = place.letters?.end,
        )
        viewModelScope.launch { notes.save(quote.copy(color = settings.quoteColor.first())) }
    }

    override fun setNote(id: Long, note: String) {
        viewModelScope.launch { notes.setNote(id, note.trim().ifEmpty { null }) }
    }

    override fun setColor(id: Long, color: QuoteColor) {
        viewModelScope.launch {
            notes.setColor(id, color)
            settings.setQuoteColor(color)
        }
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
