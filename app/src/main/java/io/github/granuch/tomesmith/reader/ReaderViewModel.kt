package io.github.granuch.tomesmith.reader

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.BookError
import io.github.granuch.tomesmith.book.BookException
import io.github.granuch.tomesmith.book.BookText
import io.github.granuch.tomesmith.book.PagesText
import io.github.granuch.tomesmith.book.PdfBook
import io.github.granuch.tomesmith.book.ReadingDirection
import io.github.granuch.tomesmith.data.BookDirectionEntity
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.ReadingDao
import io.github.granuch.tomesmith.library.EndOfBook
import io.github.granuch.tomesmith.library.nextVolume
import io.github.granuch.tomesmith.stats.Speed
import io.github.granuch.tomesmith.stats.speedOf
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ReaderState {
    data object Loading : ReaderState

    /** [error] is null when the file cannot be reached at all. */
    data class Failed(val error: BookError?, val changed: Boolean = false, val engine: Boolean = false) : ReaderState

    /** The file has a password. [wrong] is true after one that did not fit, and [possible] is false when this version of Android takes none. */
    data class Locked(val possible: Boolean, val wrong: Boolean = false, val opening: Boolean = false) : ReaderState

    class Ready(val book: OpenBook) : ReaderState {
        val segments = if (book.pages == null) chapterSegments(book.content.chapters, book.content.length) else chapterSegments(book.content.chapters, book.content.length, headingOnly = 0)
        val text = BookText(book.content)

        /** The words of a PDF; null for every other book and when nobody can tell them. */
        val pagesText = book.pages?.takeIf { it.hasLetters }?.let(::PagesText)
    }
}

class ReaderViewModel(
    private val bookId: Long,
    private val opener: BookOpener,
    private val library: LibraryDao,
    private val reading: ReadingDao,
    private val recorder: ReadingRecorder,
    private val onFileChanged: () -> Unit,
    private val saved: SavedStateHandle,
    /** A place to look at, instead of the one where the reading stopped. */
    private val visited: Int? = null,
) : ViewModel() {
    private val _state = MutableStateFlow<ReaderState>(ReaderState.Loading)
    val state: StateFlow<ReaderState> = _state.asStateFlow()

    private val _place = MutableStateFlow(Place())
    val place: StateFlow<Place> = _place.asStateFlow()

    private val _direction = MutableStateFlow(ReadingDirection.LEFT_TO_RIGHT)

    /** To which side the pages of a PDF or a comic turn. */
    val direction: StateFlow<ReadingDirection> = _direction.asStateFlow()

    /** How fast this book is read; null while nobody knows. It follows the reading. */
    val speed: StateFlow<Speed?> = combine(reading.paces(), _state) { paces, state ->
        (state as? ReaderState.Ready)?.let { speedOf(bookId, it.book.format, paces) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** What is offered after the last page. */
    val end: StateFlow<EndOfBook?> = library.books().map { books -> books.find { it.id == bookId }?.let { EndOfBook(it, nextVolume(it, books)) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setFavorite(on: Boolean) {
        viewModelScope.launch { if (on) library.addFavorite(bookId) else library.removeFavorite(bookId) }
    }

    // Survives when Android stops the app in the background.
    private val jumps = JumpHistory(saved.get<IntArray>(JUMPS)?.toList().orEmpty(), saved[TURNS] ?: 0, saved.get<IntArray>(AHEAD)?.toList().orEmpty())

    /** Until the first page is turned, the place where the reading stopped is not replaced. */
    private var visiting = false

    init {
        viewModelScope.launch { load() }
    }

    /** Tries to open the book with this password, which is forgotten at once. */
    fun unlock(password: String) {
        val locked = state.value as? ReaderState.Locked ?: return
        if (locked.opening || !locked.possible) return
        _state.value = locked.copy(opening = true)
        viewModelScope.launch { load(password) }
    }

    private suspend fun load(password: String? = null) {
        _state.value = try {
            val stopped = reading.position(bookId)?.charOffset
            ReaderState.Ready(opener.open(bookId, password)).also { ready ->
                _direction.value = ready.book.direction
                // Only once: after a restart by Android the user is somewhere else.
                visiting = visited != null && saved.get<Boolean>(ARRIVED) != true
                saved[ARRIVED] = true
                if (visiting && visited != null) {
                    if (stopped != null) jumps.jumped(from = stopped)
                    setPlace(visited.coerceIn(0, ready.book.content.length - 1), null)
                } else {
                    setPlace(stopped ?: 0, null)
                }
            }
        } catch (e: BookChangedException) {
            Log.w(TAG, "The book was replaced", e)
            onFileChanged()
            ReaderState.Failed(null, changed = true)
        } catch (e: BookException) {
            Log.w(TAG, "The book cannot be opened", e)
            if (e.error == BookError.LOCKED) ReaderState.Locked(PdfBook.takesPasswords, wrong = password != null) else ReaderState.Failed(e.error)
        } catch (e: IOException) {
            Log.w(TAG, "The file cannot be read", e)
            ReaderState.Failed(null)
        }
    }

    fun onPage(page: Page, turned: Boolean) {
        val book = (state.value as? ReaderState.Ready)?.book ?: return
        if (turned) jumps.turned()
        if (turned) visiting = false
        val offset = if (turned) page.start else place.value.offset
        setPlace(offset, page)
        recorder.pageShown(bookId, page, offset, book.content.length, turned, Visit.limitFor(speed.value?.timeFor(page.end - page.start)), visiting)
    }

    /** A text that is scrolled has come to rest with [shown] on the screen. */
    fun onRest(shown: Page, moved: Boolean) {
        val book = (state.value as? ReaderState.Ready)?.book ?: return
        if (moved) visiting = false
        val offset = if (moved) shown.start else place.value.offset
        setPlace(offset, shown)
        if (!visiting) recorder.placeReached(bookId, shown, offset, book.content.length, moved)
    }

    /** The next piece of a text that is scrolled is being read. It takes the part of a page in the statistics. */
    fun onRead(piece: Page, moved: Boolean) {
        if (moved) {
            jumps.turned()
            setPlace(place.value.offset, place.value.page)
        }
        recorder.pageRead(bookId, piece, Visit.limitFor(speed.value?.timeFor(piece.end - piece.start)))
    }

    /** Kept for this book, whatever its file says. */
    fun setDirection(direction: ReadingDirection) {
        _direction.value = direction
        viewModelScope.launch { library.saveDirection(BookDirectionEntity(bookId, direction)) }
    }

    /** The user goes to [offset] without turning pages. The page itself is reported as usual. */
    fun jump(offset: Int) {
        jumps.jumped(from = place.value.offset)
        setPlace(offset, place.value.page)
    }

    /** Returns to where the last jump began; null when there was none. */
    fun jumpBack(): Int? = returnTo(jumps.back(place.value.offset))

    /** Takes back the last [jumpBack]; null when there was none. */
    fun jumpForward(): Int? = returnTo(jumps.forward(place.value.offset))

    private fun returnTo(offset: Int?): Int? {
        if (offset == null) return null
        visiting = false
        setPlace(offset, place.value.page)
        return offset
    }

    private fun setPlace(offset: Int, page: Page?) {
        _place.value = Place(offset, page, jumps.places.lastOrNull(), jumps.ahead.lastOrNull(), jumps.justJumped)
        saved[JUMPS] = jumps.places.toIntArray()
        saved[AHEAD] = jumps.ahead.toIntArray()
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
        const val AHEAD = "ahead"
        const val TURNS = "turns"
        const val ARRIVED = "arrived"
    }
}
