package io.github.granuch.tomesmith.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.folded
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.LibraryDao
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the form begins with. [others] are the names that are taken. */
data class ShelfForm(val isNew: Boolean, val name: String, val books: List<LibraryBook>, val chosen: Set<Long>, val others: List<String>) {
    fun isTaken(name: String): Boolean = others.any { folded(it) == folded(name.trim()) }
}

class ShelfViewModel(private val shelfId: Long?, private val firstBook: Long?, private val library: LibraryDao) : ViewModel() {
    private val _form = MutableStateFlow<ShelfForm?>(null)

    /** Null until the data has arrived. Later changes do not disturb what the user is doing. */
    val form: StateFlow<ShelfForm?> = _form.asStateFlow()

    init {
        viewModelScope.launch {
            val shelves = library.shelves().first()
            val books = library.books().first().sortedBy { folded(it.title) }
            _form.value = ShelfForm(
                isNew = shelfId == null,
                name = shelves.find { it.id == shelfId }?.name.orEmpty(),
                books = books,
                chosen = if (shelfId == null) setOfNotNull(firstBook) else books.filter { it.isOn(shelfId) }.map { it.id }.toSet(),
                others = shelves.filter { it.id != shelfId }.map { it.name },
            )
        }
    }

    fun save(name: String, chosen: Set<Long>, onSaved: () -> Unit) {
        val shown = _form.value?.books ?: return
        viewModelScope.launch {
            library.saveShelf(shelfId, name.trim(), shown.map { it.id }, chosen)
            onSaved()
        }
    }

    fun remove(onRemoved: () -> Unit) {
        viewModelScope.launch {
            shelfId?.let { library.removeShelf(it) }
            onRemoved()
        }
    }
}
