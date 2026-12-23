package io.github.granuch.tomesmith.catalog

import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.BookClues
import io.github.granuch.tomesmith.data.LibraryBook
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface CatalogState {
    data object Idle : CatalogState

    data object Searching : CatalogState

    /**
     * Empty when no catalogue knows the book. [covers] arrive one after another, by their addresses. [silent] are
     * the catalogues that did not answer, and [keyRefused] says that one of them did not take the key.
     */
    data class Found(val books: List<CatalogBook>, val silent: List<String> = emptyList(), val keyRefused: Boolean = false, val covers: Map<String, ImageBitmap> = emptyMap()) : CatalogState
}

/**
 * Looks one book up. Nothing is saved here. [key] is the one for Google Books, or null. [readClues] looks into the
 * text of the book, which happens on the phone.
 */
class CatalogViewModel(
    private val key: Flow<String?>,
    private val readClues: suspend () -> BookClues,
    private val fetch: Fetch = ::download,
    /** Finds a book of the same series in the library, better ones later. */
    private val findKin: (BookClues) -> Flow<LibraryBook> = { emptyFlow() },
) : ViewModel() {
    private val _kin = MutableStateFlow<LibraryBook?>(null)
    val kin: StateFlow<LibraryBook?> = _kin.asStateFlow()

    /** Null while the book is being read. */
    private val _clues = MutableStateFlow<BookClues?>(null)
    val clues: StateFlow<BookClues?> = _clues.asStateFlow()
    private var reading: Job? = null

    /** Called when somebody wants to look the book up, because a large book takes a moment. */
    fun lookInside() {
        if (reading != null) return
        reading = viewModelScope.launch {
            val clues = try {
                readClues()
            } catch (e: IOException) {
                // The words can still be typed.
                Log.w(TAG, "The text of the book cannot be read: ${e.javaClass.simpleName}", e)
                BookClues()
            }
            _clues.value = clues
            findKin(clues).flowOn(Dispatchers.Default).collect { _kin.value = it }
        }
    }

    private val _state = MutableStateFlow<CatalogState>(CatalogState.Idle)
    val state: StateFlow<CatalogState> = _state.asStateFlow()
    private var job: Job? = null

    /** The number says exactly which book it is, so its answers go first. */
    fun search(title: String, author: String, isbn: String) = look({ it.flatten().distinct() }) { google ->
        val number = isbn.filter { it.isLetterOrDigit() }
        val catalogs = listOfNotNull(google, OpenLibrary(fetch))
        val exact = if (number.isEmpty()) emptyList() else catalogs.map { Question(it.name) { it.byIsbn(number) } }
        exact + catalogs.map { Question(it.name) { it.search(title, author) } }
    }

    /** Asks only Google, because no other catalogue looks into the books. */
    fun searchText(passages: List<String>) = look(::ranked) { google ->
        if (google == null) emptyList() else passages.filter { it.isNotBlank() }.distinct().map { Question(google.name) { google.byPassage(it) } }
    }

    private class Question(val catalog: String, val ask: () -> List<CatalogBook>)

    private fun look(order: (List<List<CatalogBook>>) -> List<CatalogBook>, questions: (GoogleBooks?) -> List<Question>) {
        job?.cancel()
        _state.value = CatalogState.Searching
        job = viewModelScope.launch {
            val answers = questions(key.first()?.let { GoogleBooks(it, fetch) }).map { question -> async(Dispatchers.IO) { question.catalog to ask(question) } }.awaitAll()
            val found = CatalogState.Found(
                books = order(answers.mapNotNull { (_, answer) -> answer.getOrNull() }),
                silent = answers.filter { (_, answer) -> answer.isFailure }.map { it.first }.distinct(),
                keyRefused = answers.any { (_, answer) -> answer.exceptionOrNull() is CatalogKeyException },
            )
            _state.value = found
            // One after another: the catalogues ask for patience.
            for (address in found.books.mapNotNull { it.thumbnail }.distinct()) {
                val picture = cover(address)?.let { data -> withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap() } } ?: continue
                _state.update { if (it is CatalogState.Found) it.copy(covers = it.covers + (address to picture)) else it }
            }
        }
    }

    private fun ask(question: Question): Result<List<CatalogBook>> = try {
        Result.success(question.ask())
    } catch (e: IOException) {
        // Android leaves the reason out when the name of the server was not found.
        Log.w(TAG, "${question.catalog} did not answer: ${e.javaClass.simpleName}", e)
        Result.failure(e)
    }

    /** [onDone] gets the large cover, or null when there is none or it did not arrive. */
    fun choose(book: CatalogBook, onDone: (ByteArray?) -> Unit) {
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = CatalogState.Idle
            onDone(book.picture?.let { cover(it) })
        }
    }

    fun close() {
        job?.cancel()
        _state.value = CatalogState.Idle
    }

    private suspend fun cover(address: String): ByteArray? = try {
        withContext(Dispatchers.IO) { fetch(address, emptyMap(), COVER_BYTES) }
    } catch (e: IOException) {
        // The words are worth something without the picture.
        Log.w(TAG, "A cover did not arrive: ${e.javaClass.simpleName}", e)
        null
    }

    private companion object {
        const val TAG = "CatalogViewModel"
    }
}
