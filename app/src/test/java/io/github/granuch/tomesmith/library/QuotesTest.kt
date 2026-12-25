package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.data.QuoteEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class QuotesTest {
    private fun book(id: Long, title: String, authors: String?) = LibraryBook(id, title, authors, null, BookFormat.FB2, BookStatus.READING, 0, null, null, null)

    private fun quote(book: Long, start: Int, note: String? = null, time: Long = 0) = QuoteEntity(book * 100 + start, book, start, start + 5, "words $start", note, time)

    @Test fun theBookQuotedLastComesFirstAndMayBeGone() {
        val groups = quotesByBook(
            listOf(quote(1, 5, time = 9), quote(2, 7, time = 3), quote(1, 8, time = 1), quote(2, 9, time = 10)),
            listOf(book(1, "One", null), book(2, "Two", null)),
            here = setOf(1),
        )
        assertEquals(listOf("Two" to false, "One" to true), groups.map { it.book.title to it.here })
        assertEquals(listOf(7, 9), groups.first().quotes.map { it.startOffset })
    }

    @Test fun aColorLeavesOutBooksWithoutIt() {
        val groups = listOf(
            BookQuotes(book(1, "One", null), listOf(quote(1, 5), quote(1, 8).copy(color = QuoteColor.RED)), here = true),
            BookQuotes(book(2, "Two", null), listOf(quote(2, 7)), here = false),
        )
        assertEquals(listOf("One" to listOf(8)), groups.only(QuoteColor.RED).map { it.book.title to it.quotes.map { quote -> quote.startOffset } })
        assertEquals(groups, groups.only(null))
        assertEquals(emptyList<BookQuotes>(), groups.only(QuoteColor.GREEN))
    }

    @Test fun otherAppsGetPlainText() {
        val group = BookQuotes(book(1, "The Road", "A. Example"), listOf(quote(1, 1), quote(1, 2, "Mine")), here = true)
        assertEquals("A. Example, The Road\n\n\u201Cwords 1\u201D\n\n\u201Cwords 2\u201D\nNote: Mine", quotesAsText(group, "Note"))
        assertEquals("The Road", quotesAsText(BookQuotes(book(1, "The Road", null), emptyList(), here = true), "Note"))
    }
}
