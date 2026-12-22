package io.github.granuch.tomesmith.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.OwnBooks
import io.github.granuch.tomesmith.settings.LibraryView
import io.github.granuch.tomesmith.settings.SettingsStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(private val library: LibraryDao, private val settings: SettingsStore, private val updater: LibraryUpdater, private val own: OwnBooks) : ViewModel() {
    /** Null until the first data has arrived from the disk. */
    val state: StateFlow<LibraryState?> = combine(settings.folder, library.books(), library.brokenFiles(), updater.state, settings.library, ::libraryState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun refresh() = updater.refresh()

    fun setView(change: (LibraryView) -> LibraryView) {
        viewModelScope.launch { settings.updateLibrary(change) }
    }

    fun setStatus(bookId: Long, status: BookStatus) {
        viewModelScope.launch { library.setStatus(bookId, status) }
    }

    fun remove(bookId: Long) {
        viewModelScope.launch { own.remove(bookId) }
    }
}
