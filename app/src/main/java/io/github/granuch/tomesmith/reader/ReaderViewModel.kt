package io.github.granuch.tomesmith.reader

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.BookError
import io.github.granuch.tomesmith.book.BookException
import io.github.granuch.tomesmith.book.BookText
import io.github.granuch.tomesmith.data.ReadingDao
import io.github.granuch.tomesmith.stats.Speed
import io.github.granuch.tomesmith.stats.speedOf
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ReaderState {
    data object Loading : ReaderState

    /** [error] is null when the file cannot be reached at all. */
    data class Failed(val error: BookError?, val changed: Boolean = false, val engine: Boolean = false) : ReaderState

    class Ready(val book: OpenBook) : ReaderState {
        val segments = chapterSegments(book.content.chapters, book.content.length)
        val text = BookText(book.content)
    }
}

class ReaderViewModel(
    private val bookId: Long,
    private val opener: BookOpener,
    private val reading: ReadingDao,
    private val recorder: ReadingRecorder,
    private val onFileChanged: () -> Unit,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow<ReaderState>(ReaderState.Loading)
    val state: StateFlow<ReaderState> = _state.asStateFlow()

    private val _place = MutableStateFlow(Place())
    val place: StateFlow<Place> = _place.asStateFlow()

    /** How fast this book is read; null while nobody knows. It follows the reading. */
    val speed: StateFlow<Speed?> = combine(reading.paces(), _state) { paces, state ->
        (state as? ReaderState.Ready)?.let { speedOf(bookId, isPdf = it.book.pdf != null, paces) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // Survives when Android stops the app in the background.
    private val jumps = JumpHistory(saved.get<IntArray>(JUMPS)?.toList().orEmpty(), saved[TURNS] ?: 0)

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        _state.value = try {
            val offset = reading.position(bookId)?.charOffset ?: 0
            ReaderState.Ready(opener.open(bookId)).also { setPlace(offset, null) }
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
        if (turned) jumps.turned()
        val offset = if (turned) page.start else place.value.offset
        setPlace(offset, page)
        recorder.pageShown(bookId, page, offset, book.content.length, turned, Visit.limitFor(speed.value?.timeFor(page.end - page.start)))
    }

    /** The user goes to [offset] without turning pages. The page itself is reported as usual. */
    fun jump(offset: Int) {
        jumps.jumped(from = place.value.offset)
        setPlace(offset, place.value.page)
    }

    /** Returns to where the last jump began; null when there was none. */
    fun jumpBack(): Int? {
        val offset = jumps.back() ?: return null
        setPlace(offset, place.value.page)
        return offset
    }

    private fun setPlace(offset: Int, page: Page?) {
        _place.value = Place(offset, page, jumps.places.lastOrNull(), jumps.justJumped)
        saved[JUMPS] = jumps.places.toIntArray()
        saved[TURNS] = jumps.turns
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
        const val JUMPS = "jumps"
        const val TURNS = "turns"
    }
}
