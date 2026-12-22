package io.github.granuch.tomesmith.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.BookText
import io.github.granuch.tomesmith.data.BookmarkEntity
import io.github.granuch.tomesmith.data.NotesDao
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the user leaves in the open book. */
class NotesViewModel(private val bookId: Long, private val notes: NotesDao) : ViewModel() {
    val bookmarks: StateFlow<List<BookmarkEntity>> = notes.bookmarks(bookId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Puts a bookmark on [page] or takes it away. [text] is null for a book without text. */
    fun toggleBookmark(page: Page, text: BookText?) {
        viewModelScope.launch {
            notes.toggle(BookmarkEntity(bookId = bookId, charOffset = page.start, excerpt = text?.excerpt(page.start).orEmpty(), createdAt = System.currentTimeMillis()), page.end)
        }
    }

    fun removeBookmark(id: Long) {
        viewModelScope.launch { notes.removeBookmark(id) }
    }
}

/** Whether [page] has a bookmark. */
fun hasBookmark(bookmarks: List<BookmarkEntity>, page: Page?): Boolean = page != null && bookmarks.any { it.charOffset >= page.start && it.charOffset < page.end }
