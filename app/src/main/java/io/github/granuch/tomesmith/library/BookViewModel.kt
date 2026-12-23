package io.github.granuch.tomesmith.library

import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.TextEncoding
import io.github.granuch.tomesmith.book.folded
import io.github.granuch.tomesmith.book.sortNameOf
import io.github.granuch.tomesmith.data.BookEncodingEntity
import io.github.granuch.tomesmith.data.BookEntity
import io.github.granuch.tomesmith.data.BookFileEntity
import io.github.granuch.tomesmith.data.BookFinishEntity
import io.github.granuch.tomesmith.data.BookRemover
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.NotesDao
import io.github.granuch.tomesmith.data.ReadingDao
import io.github.granuch.tomesmith.data.OwnCovers
import io.github.granuch.tomesmith.data.Removal
import io.github.granuch.tomesmith.data.ShelfBookEntity
import io.github.granuch.tomesmith.data.ShelfEntity
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RemovalProblem { PERMISSION, OTHER_FOLDER, FAILED }

/** Everything the page of one book shows. [stored] is what the file says. */
data class BookDetails(val book: LibraryBook, val stored: BookEntity, val files: List<BookFileEntity>, val shelves: List<ShelfEntity>, val encoding: TextEncoding?, val quotes: Int = 0, val annotation: String? = null, val finishes: List<BookFinishEntity> = emptyList())

class BookViewModel(private val bookId: Long, private val library: LibraryDao, private val reading: ReadingDao, notes: NotesDao, private val remover: BookRemover) : ViewModel() {
    /** Why the book is still there after the user wanted to delete it. */
    private val _problem = MutableStateFlow<RemovalProblem?>(null)
    val problem: StateFlow<RemovalProblem?> = _problem.asStateFlow()

    /** Null until the data has arrived from the disk. */
    val state: StateFlow<BookDetails?> = combine(
        library.shownBook(bookId), library.bookChanges(bookId), library.fileChanges(bookId), library.shelves(), library.encodingChanges(bookId),
    ) { book, stored, files, shelves, encoding ->
        if (book == null || stored == null) null else BookDetails(book, stored, files, shelves.sortedBy { folded(it.name) }, encoding)
    }.combine(notes.quotes(bookId)) { details, quotes -> details?.copy(quotes = quotes.size) }
        .combine(library.annotationChanges(bookId)) { details, annotation -> details?.copy(annotation = annotation) }
        .combine(reading.finishesOf(bookId)) { details, finishes -> details?.copy(finishes = finishes) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setStatus(status: BookStatus) {
        viewModelScope.launch { library.setStatus(bookId, status) }
    }

    /** The user knows the day but not the hour, so it is noon. Null for [old] adds a day. */
    fun setFinish(old: BookFinishEntity?, day: LocalDate) {
        val zone = ZoneId.systemDefault()
        val time = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        viewModelScope.launch { reading.saveFinish(BookFinishEntity(old?.id ?: 0, bookId, time, zone.id)) }
    }

    fun removeFinish(finish: BookFinishEntity) {
        viewModelScope.launch { reading.removeFinish(finish.id) }
    }

    fun setFavorite(on: Boolean) {
        viewModelScope.launch { if (on) library.addFavorite(bookId) else library.removeFavorite(bookId) }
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

/** What the form begins with, and what the file says. [fileCover] is the cover in the book itself, and [ownCover] says whether the user has chosen another. */
data class BookForm(val current: BookFields, val file: BookFields, val book: LibraryBook, val fileCover: String?, val ownCover: Boolean)

/** What happens to the cover when the form is saved. */
sealed interface CoverChoice {
    data object Keep : CoverChoice

    data object FromFile : CoverChoice

    class New(val data: ByteArray, val preview: ImageBitmap) : CoverChoice
}

class CorrectionViewModel(private val bookId: Long, private val library: LibraryDao, private val covers: OwnCovers) : ViewModel() {
    private val _cover = MutableStateFlow<CoverChoice>(CoverChoice.Keep)
    val cover: StateFlow<CoverChoice> = _cover.asStateFlow()

    /** The chosen file was not a picture, or could not be stored. */
    private val _coverFailed = MutableStateFlow(false)
    val coverFailed: StateFlow<Boolean> = _coverFailed.asStateFlow()

    fun chooseCover(data: ByteArray?) {
        viewModelScope.launch {
            val preview = data?.let { withContext(Dispatchers.Default) { previewOf(it) } }
            _coverFailed.value = preview == null
            if (data != null && preview != null) _cover.value = CoverChoice.New(data, preview)
        }
    }

    fun coverFromFile() {
        _coverFailed.value = false
        _cover.value = CoverChoice.FromFile
    }

    /** A photo may be huge, and only a small copy of it is shown. */
    private fun previewOf(data: ByteArray): ImageBitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, options)
        if (options.outWidth <= 0) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = (options.outWidth / 480).coerceAtLeast(1)
        return BitmapFactory.decodeByteArray(data, 0, data.size, options)?.asImageBitmap()
    }

    private val _form = MutableStateFlow<BookForm?>(null)
    val form: StateFlow<BookForm?> = _form.asStateFlow()

    init {
        viewModelScope.launch {
            val file = library.fileMetadata(bookId) ?: return@launch
            val book = library.shownBook(bookId).first() ?: return@launch
            _form.value = BookForm(file.fields(library.correction(bookId)), file.fields(), book, library.book(bookId)?.coverFile, library.hasOwnCover(bookId))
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
            if (saveCover()) onSaved() else _coverFailed.value = true
        }
    }

    private suspend fun saveCover(): Boolean = when (val choice = _cover.value) {
        CoverChoice.Keep -> true
        CoverChoice.FromFile -> {
            covers.remove(bookId)
            true
        }
        is CoverChoice.New -> try {
            covers.set(bookId, choice.data)
        } catch (e: IOException) {
            Log.e("CorrectionViewModel", "The cover cannot be stored", e)
            false
        }
    }
}
