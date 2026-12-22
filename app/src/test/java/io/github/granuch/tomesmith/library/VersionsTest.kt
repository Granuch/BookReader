package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.VersionFacts
import org.junit.Assert.assertEquals
import org.junit.Test

class VersionsTest {
    private fun book(id: Long, title: String, identifier: String? = null, author: String? = "Anna Example", at: Long = id, number: Double? = null, kept: Boolean = false, format: BookFormat = BookFormat.EPUB) =
        VersionFacts(id, format, title, author, number, identifier, at, kept)

    private fun found(vararg books: VersionFacts) = versions(books.toList()).map { group -> group.newest.id to group.old.map { it.id } }

    @Test fun theNewestFileStaysAndTheOthersAreOld() {
        assertEquals(listOf(2L to listOf(3L, 1L)), found(book(1, "The Road", "x", at = 10), book(2, "The road", "x", at = 30), book(3, "The Road", "x", at = 20), book(4, "The River", "y")))
        // The author was corrected between the versions, but the number stayed.
        assertEquals(listOf(2L to listOf(1L)), found(book(1, "The Road", "x", author = "Anna"), book(2, "The Road", "x")))
    }

    @Test fun differentBooksWithTheSameTitleAreNotVersions() {
        assertEquals("Another number", emptyList<Any>(), found(book(1, "Unknown", "x"), book(2, "Unknown", "y")))
        assertEquals("Another author", emptyList<Any>(), found(book(1, "Poems"), book(2, "Poems", author = "Somebody Else")))
        assertEquals("Nobody knows the author", emptyList<Any>(), found(book(1, "Notes", author = null), book(2, "Notes", author = null)))
        assertEquals("Another volume", emptyList<Any>(), found(book(1, "The Road", "x", number = 1.0), book(2, "The Road", "x", number = 2.0)))
        assertEquals("The same book for another program", emptyList<Any>(), found(book(1, "The Road"), book(2, "The Road", format = BookFormat.FB2)))
    }

    @Test fun withoutANumberTheAuthorsDecide() = assertEquals(listOf(2L to listOf(1L)), found(book(1, "Стёпь", author = "А. Чехов"), book(2, "Степь", author = "а. чехов")))

    @Test fun whatTheUserKeptIsNotOfferedAgain() {
        assertEquals(emptyList<Any>(), found(book(1, "The Road", "x", kept = true), book(2, "The Road", "x")))
        // A third version makes the second one old, and only that one is asked about.
        assertEquals(listOf(3L to listOf(2L)), found(book(1, "The Road", "x", kept = true), book(2, "The Road", "x"), book(3, "The Road", "x")))
    }
}
