package io.github.granuch.tomesmith.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.BookError
import io.github.granuch.tomesmith.book.BookException
import io.github.granuch.tomesmith.data.OwnBooks
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ImportState {
    data object Idle : ImportState

    data object Working : ImportState

    /** The book is in the library and has to be shown. */
    data class Done(val bookId: Long) : ImportState

    /** [error] is null when the file could not be read at all. */
    data class Failed(val error: BookError?) : ImportState
}

/** Takes a book from another app: "Open with" or "Share". */
class ImportViewModel(private val resolver: ContentResolver, private val books: OwnBooks) : ViewModel() {
    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state.asStateFlow()
    private var job: Job? = null

    fun open(uri: Uri) {
        job?.cancel()
        _state.value = ImportState.Working
        job = viewModelScope.launch {
            _state.value = try {
                ImportState.Done(books.add(withContext(Dispatchers.IO) { name(uri) }) { stream(uri) })
            } catch (e: BookException) {
                Log.w(TAG, "The file is not a readable book", e)
                ImportState.Failed(e.error)
            } catch (e: IOException) {
                Log.w(TAG, "The file cannot be read", e)
                ImportState.Failed(null)
            }
        }
    }

    fun finish() {
        _state.value = ImportState.Idle
    }

    /** Only used as a title when the book has none, so a failure here does not matter. */
    private fun name(uri: Uri): String {
        val name = try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (e: RuntimeException) {
            Log.w(TAG, "The file has no name", e)
            null
        }
        return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "book"
    }

    private fun stream(uri: Uri): InputStream = try {
        resolver.openInputStream(uri)
    } catch (e: RuntimeException) {
        // The other app may have given no permission or may have been stopped.
        throw IOException("Cannot open the file", e)
    } ?: throw IOException("Cannot open the file")

    private companion object {
        const val TAG = "ImportViewModel"
    }
}
