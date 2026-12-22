package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import org.junit.Assert.assertEquals
import org.junit.Test

class ReviewTest {
    private fun book(id: Long, title: String, authors: String?, format: BookFormat = BookFormat.FB2) =
        LibraryBook(id, title, authors, null, format, BookStatus.PLANNED, 0, null, null, null)

    @Test fun findsTheBooksWithoutATitleOrAnAuthor() {
        val books = listOf(
            book(1, "unknown - Adm123", null), book(2, "Степь", "Антон Чехов"), book(3, "Unknown", "Somebody"), book(4, "A road", " ", BookFormat.PDF),
            book(5, "Lantern Street", null, BookFormat.CBZ), book(6, "My notes", null),
        )
        assertEquals("By title, and without comics", listOf(4L, 3L, 1L), withoutData(books, listOf(6L)).map { it.id })
    }
}
