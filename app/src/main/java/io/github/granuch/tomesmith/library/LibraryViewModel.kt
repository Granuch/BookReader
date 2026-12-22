package io.github.granuch.tomesmith.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.settings.LibraryView
import io.github.granuch.tomesmith.settings.SettingsStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(library: LibraryDao, private val settings: SettingsStore, private val updater: LibraryUpdater) : ViewModel() {
    /** Null until the first data has arrived from the disk. */
    val state: StateFlow<LibraryState?> = combine(
        combine(library.books(), library.shelves(), library.versionFacts(), ::Triple), settings.folder, library.brokenFiles(), updater.state, settings.library,
    ) { (books, shelves, facts), folder, broken, scan, view ->
        libraryState(folder, books, broken, scan, view, shelves).copy(oldVersions = versions(facts).sumOf { it.old.size })
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun refresh() = updater.refresh()

    fun setView(change: (LibraryView) -> LibraryView) {
        viewModelScope.launch { settings.updateLibrary(change) }
    }
}
