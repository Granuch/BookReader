package com.bookreader.app.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bookreader.app.data.LibraryDao
import com.bookreader.app.settings.SettingsStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class LibraryViewModel(library: LibraryDao, settings: SettingsStore, private val updater: LibraryUpdater) : ViewModel() {
    /** Null until the first data has arrived from the disk. */
    val state: StateFlow<LibraryState?> = combine(settings.folder, library.books(), library.brokenFiles(), updater.state, ::libraryState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun refresh() = updater.refresh()
}
