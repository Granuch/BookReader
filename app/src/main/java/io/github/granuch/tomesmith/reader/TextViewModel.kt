package io.github.granuch.tomesmith.reader

import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.settings.SettingsStore
import io.github.granuch.tomesmith.settings.TextFont
import io.github.granuch.tomesmith.settings.TextSettings
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [brightness] is null for the brightness of the phone. */
data class Look(val text: TextSettings, val brightness: Float?)

/** The look of the page, changed in the reader. */
class TextViewModel(private val settings: SettingsStore, private val fonts: FontStore) : ViewModel() {
    /** Null until the settings have arrived from the disk. */
    val look: StateFlow<Look?> = combine(settings.text, settings.brightness, ::Look).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _fontError = MutableStateFlow<Int?>(null)

    /** Why the chosen font file was not taken. */
    @get:StringRes
    val fontError: StateFlow<Int?> = _fontError.asStateFlow()

    fun change(change: (TextSettings) -> TextSettings) {
        _fontError.value = null
        viewModelScope.launch { settings.updateText(change) }
    }

    fun setBrightness(level: Float?) {
        viewModelScope.launch { settings.setBrightness(level) }
    }

    fun addFont(uri: Uri) {
        viewModelScope.launch {
            _fontError.value = try {
                val font = fonts.add(uri)
                settings.updateText { it.copy(font = TextFont.OWN, ownFont = font) }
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
