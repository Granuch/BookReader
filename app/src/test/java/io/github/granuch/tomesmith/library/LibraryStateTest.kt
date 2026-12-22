package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.ShelfEntity
import io.github.granuch.tomesmith.settings.BookOrder
import io.github.granuch.tomesmith.settings.LibraryGroup
import io.github.granuch.tomesmith.settings.LibraryView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryStateTest {
    @Test fun favoritesAreAGroupOfTheirOwn() {
        fun book(id: Long, star: Boolean) = LibraryBook(id, "B$id", null, null, BookFormat.FB2, BookStatus.READING, 0, null, null, id, favorite = star)
        fun ids(vararg books: LibraryBook, query: String = "") = libraryState("f", books.toList(), emptyList(), ScanState.IDLE, LibraryView(LibraryGroup.FAVORITES)).sections(query).flatMap { it.books }.map { it.id }
        assertEquals("Also the book that is being read", listOf(3L, 1L), ids(book(3, true), book(2, false), book(1, true)))
        assertEquals(emptyList<Long>(), ids(book(2, false)))
        assertEquals(listOf(1L), ids(book(3, true), book(1, true), book(2, false), query = "b1"))
    }

    private fun book(id: Long, status: BookStatus = BookStatus.PLANNED, offset: Int? = null, length: Int? = null, lastReadAt: Long? = null) =
        LibraryBook(id, "Book $id", null, null, BookFormat.FB2, status, 0, offset, length, lastReadAt)

    private fun state(vararg books: LibraryBook) = libraryState("folder", books.toList(), emptyList(), ScanState.IDLE, LibraryView())

    @Test fun theBookReadLastIsCurrentAndNotRepeatedBelow() {
        val state = state(book(3, BookStatus.READING, 5, 10, 200), book(1, BookStatus.READING, 5, 10, 100), book(2))
        assertEquals(3L, state.current?.id)
        assertEquals(listOf(1L, 2L), state.sections().single().books.map { it.id })
        assertEquals(3, state.bookCount)
    }

    private fun named(id: Long, title: String, author: String? = null, series: String? = null, number: Double? = null, status: BookStatus = BookStatus.PLANNED, added: Long = 0) =
        LibraryBook(id, title, author, null, BookFormat.FB2, status, added, null, null, null, false, author, series, number)

    private val shelf = listOf(
        named(1, "Ёлка", "Толстой, Лев", added = 5), named(2, "Второй том", "Азимов, Айзек", "Основание", 2.0, BookStatus.FINISHED), named(3, "Ель", null, added = 9),
        named(4, "Первый том", "Азимов, Айзек", "Основание", 1.0, BookStatus.DROPPED), named(5, "Без номера", "азимов, айзек", "Основание"), named(6, "Жук", "Ёлкин, Пётр"),
    )

    private fun shown(view: LibraryView, query: String = "") =
        libraryState("folder", shelf, emptyList(), ScanState.IDLE, view).sections(query).map { (it.name ?: it.status?.name) to it.books.map { book -> book.id } }

    @Test fun authorsAreInAlphabeticalOrderAndTheUnknownOnesLast() {
        val sections = shown(LibraryView(LibraryGroup.AUTHORS))
        // The Russian letter yo stands next to ye and not after ya.
        assertEquals(listOf("Азимов, Айзек" to listOf(5L, 2L, 4L), "Ёлкин, Пётр" to listOf(6L), "Толстой, Лев" to listOf(1L), null to listOf(3L)), sections)
        assertEquals(listOf("А" to 0, "Е" to 1, "Т" to 2), letters(libraryState("folder", shelf, emptyList(), ScanState.IDLE, LibraryView(LibraryGroup.AUTHORS)).sections()))
    }

    @Test fun aSeriesIsInTheOrderOfItsNumbers() {
        assertEquals(listOf("Основание" to listOf(4L, 2L, 5L), null to listOf(1L, 3L, 6L)), shown(LibraryView(LibraryGroup.SERIES)))
        assertEquals("3 2.5", listOf(3.0, 2.5).joinToString(" ", transform = ::seriesNumber))
    }

    @Test fun aBookIsUnderEveryGenreAndUnknownCodesStayReadable() {
        val names = GenreNames(listOf("sf|Science fiction", "sf_etc|Science fiction", "love|Romance"))
        val books = listOf(
            named(1, "B").copy(genres = "sf\nLove"), named(2, "A").copy(genres = "sf_etc\nsf"), named(3, "C").copy(genres = "new_code"), named(4, "D"),
            named(5, "E").copy(genres = "science Fiction"),
        )
        val sections = libraryState("folder", books, emptyList(), ScanState.IDLE, LibraryView(LibraryGroup.GENRES)).sections(genres = names)
        assertEquals(
            listOf("New code" to listOf(3L), "Romance" to listOf(1L), "Science fiction" to listOf(2L, 1L, 5L), null to listOf(4L)),
            sections.map { it.name to it.books.map(LibraryBook::id) },
        )
        // The list on the screen fails when two of its items have the same key.
        assertEquals(sections.size, sections.map(Section::key).toSet().size)
    }

    @Test fun shelvesWithTheEmptyOnesAndTheRestLast() {
        val shelves = listOf(ShelfEntity(1, "Later"), ShelfEntity(11, "Cottage"), ShelfEntity(2, "Empty"))
        val books = listOf(named(1, "B").copy(shelves = "11\n1"), named(2, "A").copy(shelves = "11"), named(3, "C"))
        val state = libraryState("folder", books, emptyList(), ScanState.IDLE, LibraryView(LibraryGroup.SHELVES, BookOrder.TITLE), shelves)
        fun shown(query: String) = state.sections(query).map { Triple(it.name, it.shelf, it.books.map(LibraryBook::id)) }
        assertEquals(listOf(Triple("Cottage", 11L, listOf(2L, 1L)), Triple("Empty", 2L, emptyList()), Triple("Later", 1L, listOf(1L)), Triple(null, null, listOf(3L))), shown(""))
        assertEquals(listOf(Triple("Cottage", 11L, listOf(1L)), Triple("Later", 1L, listOf(1L))), shown("b"))
        // Nobody has made a shelf yet.
        assertEquals(listOf(null), state.copy(shelves = emptyList(), books = listOf(named(3, "C"))).sections().map { it.name })
    }

    @Test fun aNameOfAShelfIsTakenInAnyCase() {
        val form = ShelfForm(false, "Later", emptyList(), emptySet(), listOf("Ёлки"))
        assertTrue(form.isTaken(" елки "))
        assertFalse(form.isTaken("Later"))
    }

    @Test fun statusesAndOrders() {
        assertEquals(listOf("PLANNED" to listOf(5L, 1L, 3L, 6L), "FINISHED" to listOf(2L), "DROPPED" to listOf(4L)), shown(LibraryView(LibraryGroup.STATUS, BookOrder.TITLE)))
        assertEquals(listOf(3L, 1L), shown(LibraryView(order = BookOrder.ADDED)).single().second.take(2))
        assertEquals(3L, shown(LibraryView(order = BookOrder.AUTHOR)).single().second.last())
    }

    @Test fun searchLooksAtTitleAuthorAndSeries() {
        assertEquals(listOf(4L), shown(LibraryView(), "  ПЕРВЫЙ азимов ").single().second)
        assertEquals(listOf(1L, 6L), shown(LibraryView(order = BookOrder.TITLE), "елк").single().second)
        assertEquals(3, shown(LibraryView(), "основание").single().second.size)
        assertEquals(emptyList<Any>(), shown(LibraryView(LibraryGroup.STATUS), "xyz"))
    }

    @Test fun theCurrentBookIsFoundToo() {
        val state = state(book(1, BookStatus.READING, 5, 10, 100), book(2))
        assertEquals(listOf(1L), state.sections("book 1").single().books.map { it.id })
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
