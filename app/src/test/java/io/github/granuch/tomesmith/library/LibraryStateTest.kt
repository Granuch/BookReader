package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryStateTest {
    private fun book(id: Long, status: BookStatus = BookStatus.PLANNED, offset: Int? = null, length: Int? = null, lastReadAt: Long? = null) =
        LibraryBook(id, "Book $id", null, null, BookFormat.FB2, status, 0, offset, length, lastReadAt)

    private fun state(vararg books: LibraryBook) = libraryState("folder", books.toList(), emptyList(), ScanState.IDLE)

    @Test fun theBookReadLastIsCurrentAndNotRepeatedBelow() {
        val state = state(book(3, BookStatus.READING, 5, 10, 200), book(1, BookStatus.READING, 5, 10, 100), book(2))
        assertEquals(3L, state.current?.id)
        assertEquals(listOf(1L, 2L), state.others.map { it.id })
        assertEquals(3, state.bookCount)
    }

    @Test fun finishedAndDroppedBooksAreNotCurrent() {
        val state = state(book(3, BookStatus.FINISHED, 9, 10, 300), book(2, BookStatus.DROPPED, 1, 10, 200), book(1, BookStatus.READING, 5, 10, 100))
        assertEquals(1L, state.current?.id)
        assertNull(state(book(3, BookStatus.FINISHED, 9, 10, 300)).current)
    }

    @Test fun progressIsSafeWithoutDataAndNeverRoundsUpToTheEnd() {
        assertEquals(0, book(1).percent)
        assertEquals(0, book(1, offset = 0, length = 0).percent)
        assertEquals(99, book(1, BookStatus.READING, 9_999, 10_000, 1).percent)
        assertEquals(100, book(1, BookStatus.READING, 12_000, 10_000, 1).percent)
        assertEquals(100, book(1, BookStatus.FINISHED, 9_000, 10_000, 1).percent)
    }
}
