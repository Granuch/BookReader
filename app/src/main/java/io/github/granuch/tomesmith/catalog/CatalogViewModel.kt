package io.github.granuch.tomesmith.catalog

import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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

/** Looks one book up. Nothing is saved here. [key] is the one for Google Books, or null. */
class CatalogViewModel(private val key: Flow<String?>, private val fetch: Fetch = ::download) : ViewModel() {
    private val _state = MutableStateFlow<CatalogState>(CatalogState.Idle)
    val state: StateFlow<CatalogState> = _state.asStateFlow()
    private var job: Job? = null

    fun search(title: String, author: String) {
        job?.cancel()
        _state.value = CatalogState.Searching
        job = viewModelScope.launch {
            val catalogs = listOfNotNull(key.first()?.let { GoogleBooks(it, fetch) }, OpenLibrary(fetch))
            val answers = catalogs.map { catalog -> async(Dispatchers.IO) { catalog.name to ask(catalog, title, author) } }.awaitAll()
            val found = CatalogState.Found(
                books = answers.flatMap { (_, answer) -> answer.getOrDefault(emptyList()) },
                silent = answers.filter { (_, answer) -> answer.isFailure }.map { it.first },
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

    private fun ask(catalog: Catalog, title: String, author: String): Result<List<CatalogBook>> = try {
        Result.success(catalog.search(title, author))
    } catch (e: IOException) {
        // Android leaves the reason out when the name of the server was not found.
        Log.w(TAG, "${catalog.name} did not answer: ${e.javaClass.simpleName}", e)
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
