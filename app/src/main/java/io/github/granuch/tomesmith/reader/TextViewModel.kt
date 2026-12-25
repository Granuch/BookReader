package io.github.granuch.tomesmith.reader

import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.BookTextEntity
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.settings.BookText
import io.github.granuch.tomesmith.settings.SettingsStore
import io.github.granuch.tomesmith.settings.TextFont
import io.github.granuch.tomesmith.settings.TextSettings
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** [brightness] is null for the brightness of the phone. [own] tells that changes are meant for this book only. */
data class Look(val text: TextSettings, val brightness: Float?, val own: Boolean)

/** The look of the page, changed in the reader. */
class TextViewModel(private val bookId: Long, private val settings: SettingsStore, private val library: LibraryDao, private val fonts: FontStore) : ViewModel() {
    /** Null until the settings have arrived from the disk. */
    val look: StateFlow<Look?> = combine(settings.text, settings.brightness, library.bookTextChanges(bookId)) { all, brightness, own ->
        Look(own?.text?.over(all) ?: all, brightness, own != null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _fontError = MutableStateFlow<Int?>(null)

    /** Why the chosen font file was not taken. */
    @get:StringRes
    val fontError: StateFlow<Int?> = _fontError.asStateFlow()

    fun change(change: (TextSettings) -> TextSettings) {
        _fontError.value = null
        viewModelScope.launch { adjust(change) }
    }

    /** One change after the other, so that two quick taps on "larger" are never counted as one. */
    private val changes = Mutex()

    private suspend fun adjust(change: (TextSettings) -> TextSettings) = changes.withLock {
        val own = library.bookText(bookId) ?: return@withLock settings.updateText(change)
        val before = own.text.over(settings.text.first())
        val after = change(before).valid()
        library.saveBookText(own.copy(text = own.text.changed(before, after)))
        settings.updateText { BookText.shared(it, before, after) }
    }

    /** From now on changes are meant for this book only, or the book looks like all others again. */
    fun setOwn(own: Boolean) {
        viewModelScope.launch {
            changes.withLock { if (!own) library.removeBookText(bookId) else if (library.bookText(bookId) == null) library.saveBookText(BookTextEntity(bookId, BookText())) }
        }
    }

    fun setBrightness(level: Float?) {
        viewModelScope.launch { settings.setBrightness(level) }
    }

    fun addFont(uri: Uri) {
        viewModelScope.launch {
            _fontError.value = try {
                val font = fonts.add(uri)
                adjust { it.copy(font = TextFont.OWN, ownFont = font) }
                fonts.clean(font)
                null
            } catch (e: NotAFontException) {
                Log.w(TAG, "The file is not a font", e)
                R.string.font_not_a_font
            } catch (e: IOException) {
                Log.w(TAG, "The font cannot be copied", e)
                R.string.font_failed
            }
        }
    }

    private companion object {
        const val TAG = "TextViewModel"
    }
}
