package io.github.granuch.tomesmith.reader

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.BookError
import io.github.granuch.tomesmith.book.BookException
import io.github.granuch.tomesmith.data.ReadingDao
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ReaderState {
    data object Loading : ReaderState

    /** [error] is null when the file cannot be reached at all. */
    data class Failed(val error: BookError?, val changed: Boolean = false, val engine: Boolean = false) : ReaderState

    class Ready(val book: OpenBook) : ReaderState {
        val segments = chapterSegments(book.content.chapters, book.content.length)
    }
}

class ReaderViewModel(
    private val bookId: Long,
    private val opener: BookOpener,
    private val reading: ReadingDao,
    private val recorder: ReadingRecorder,
    private val onFileChanged: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow<ReaderState>(ReaderState.Loading)
    val state: StateFlow<ReaderState> = _state.asStateFlow()

    private val _page = MutableStateFlow<Page?>(null)
    val page: StateFlow<Page?> = _page.asStateFlow()

    /** The place to show when the screen is created again, for example after a rotation. */
    var offset = 0
        private set

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        _state.value = try {
            offset = reading.position(bookId)?.charOffset ?: 0
            ReaderState.Ready(opener.open(bookId))
        } catch (e: BookChangedException) {
            Log.w(TAG, "The book was replaced", e)
            onFileChanged()
            ReaderState.Failed(null, changed = true)
        } catch (e: BookException) {
            Log.w(TAG, "The book cannot be opened", e)
            ReaderState.Failed(e.error)
        } catch (e: IOException) {
            Log.w(TAG, "The file cannot be read", e)
            ReaderState.Failed(null)
        }
    }

    fun onPage(page: Page, turned: Boolean) {
        val book = (state.value as? ReaderState.Ready)?.book ?: return
        if (turned) offset = page.start
        _page.value = page
        recorder.pageShown(bookId, page, offset, book.content.length)
    }

    /** The text was parsed, but the page engine could not show it. */
    fun onFailure() {
        val ready = state.value as? ReaderState.Ready ?: return
        _state.value = ReaderState.Failed(null, engine = true)
        ready.book.close()
    }

    override fun onCleared() {
        recorder.closed()
        (state.value as? ReaderState.Ready)?.book?.close()
    }

    private companion object {
        const val TAG = "ReaderViewModel"
    }
}
