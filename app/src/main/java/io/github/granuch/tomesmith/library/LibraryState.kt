package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.BrokenFile
import io.github.granuch.tomesmith.data.LibraryBook

/** Everything the library screen shows. [folder] is null until the user has chosen one. */
data class LibraryState(
    val folder: String?,
    val bookCount: Int,
    /** The book being read now, shown large above the others. */
    val current: LibraryBook?,
    val others: List<LibraryBook>,
    val broken: List<BrokenFile>,
    val scan: ScanState,
)

/** [books] come from the database with the book read last at the top. */
fun libraryState(folder: String?, books: List<LibraryBook>, broken: List<BrokenFile>, scan: ScanState): LibraryState {
    val current = books.firstOrNull { it.status == BookStatus.READING && it.lastReadAt != null }
    return LibraryState(folder, books.size, current, books.filter { it !== current }, broken, scan)
}

/** The part of the book before the current position, from 0 to 1. A finished book is always full. */
val LibraryBook.progress: Float
    get() {
        val offset = charOffset ?: 0
        val total = length ?: 0
        return when {
            status == BookStatus.FINISHED -> 1f
            total <= 0 -> 0f
            else -> (offset.toFloat() / total).coerceIn(0f, 1f)
        }
    }

/** Rounded down, so that "100%" is only shown at the very end. */
val LibraryBook.percent: Int
    get() = (progress * 100).toInt()
