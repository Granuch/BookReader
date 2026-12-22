package io.github.granuch.tomesmith.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.data.BookRemover
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.Removal
import io.github.granuch.tomesmith.data.VersionKeptEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** [books] are all books by their id. */
class VersionsState(val groups: List<VersionGroup>, val books: Map<Long, LibraryBook>)

class VersionsViewModel(private val library: LibraryDao, private val cleaner: VersionCleaner, private val remover: BookRemover) : ViewModel() {
    private val _state = MutableStateFlow<VersionsState?>(null)

    /** Null until the data has arrived. It does not change by itself, so that nothing moves under the finger. */
    val state: StateFlow<VersionsState?> = _state.asStateFlow()

    private val _problem = MutableStateFlow<RemovalProblem?>(null)
    val problem: StateFlow<RemovalProblem?> = _problem.asStateFlow()

    private val _working = MutableStateFlow(false)
    val working: StateFlow<Boolean> = _working.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        _state.value = VersionsState(versions(library.versionFacts().first()), library.books().first().associateBy { it.id })
    }

    /** Deletes the [chosen] versions. The others are remembered as wanted. */
    fun clean(chosen: Set<Long>, onDone: () -> Unit) {
        val groups = _state.value?.groups ?: return
        if (_working.value) return
        _working.value = true
        viewModelScope.launch {
            var result = Removal.DONE
            for (group in groups) {
                val (delete, keep) = group.old.map { it.id }.partition { it in chosen }
                if (delete.isNotEmpty()) result = cleaner.clean(group.newest.id, delete)
                if (result != Removal.DONE) break
                library.keepVersions(keep.map(::VersionKeptEntity))
            }
            _working.value = false
            if (result == Removal.DONE) return@launch onDone()
            // A part may be done already.
            load()
            _problem.value = if (result == Removal.NEEDS_PERMISSION) RemovalProblem.PERMISSION else RemovalProblem.FAILED
        }
    }

    fun allowAndClean(folder: String, chosen: Set<Long>, onDone: () -> Unit) {
        _problem.value = null
        viewModelScope.launch { if (remover.allow(folder)) clean(chosen, onDone) else _problem.value = RemovalProblem.OTHER_FOLDER }
    }

    fun closeProblem() {
        _problem.value = null
    }
}
