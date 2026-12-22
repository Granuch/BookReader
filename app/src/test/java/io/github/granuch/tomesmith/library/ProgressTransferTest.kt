package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.FbReader
import io.github.granuch.tomesmith.data.ForeignProgress
import io.github.granuch.tomesmith.data.LibraryBook
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ProgressTransferTest {
    private fun book(status: BookStatus = BookStatus.PLANNED, offset: Int? = null) = LibraryBook(1, "A", null, null, BookFormat.EPUB, status, 0, offset, offset?.let { 1000 }, offset?.let { 5L })

    private fun planned(book: LibraryBook, read: Long, total: Long) = plan(book, ForeignProgress("", read, total, 77), 1000)?.let { Triple(it.from, it.to, it.change.status) to it.change.position.charOffset }

    @Test fun onlyProgressIsTaken() {
        assertEquals(Triple(0, 25, BookStatus.READING) to 250, planned(book(), 1, 4))
        assertEquals(Triple(10, 25, BookStatus.READING) to 250, planned(book(BookStatus.READING, 100), 1, 4))
        assertEquals(Triple(10, 100, BookStatus.FINISHED) to 999, planned(book(BookStatus.READING, 100), 297, 297))
        assertNull("Further here", planned(book(BookStatus.READING, 300), 1, 4))
        assertNull("The same percent", planned(book(BookStatus.READING, 251), 2519, 10000))
        assertNull("Not begun there", planned(book(), 0, 297))
    }

    @Test fun whatTheUserHasDecidedStays() {
        assertNull(planned(book(BookStatus.FINISHED, 100), 1, 2))
        assertNull(planned(book(BookStatus.DROPPED, 100), 2, 2))
    }

    /** The answers have the form that FBReader 3.1.7 gives. */
    private fun entry(id: Int, progress: String) = "<?xml version='1.1' encoding='UTF-8'?><entry>\n<id state=\"0\">\n$id</id><title>1 &lt;progress</title>\n$progress\n</entry>"

    @Test fun readsTheAnswersOfFbReader() {
        val good = entry(53, "<progress numerator=\"4\" denominator=\"297\"/>")
        val asked = ArrayList<String>()
        val reader = FbReader { name, argument ->
            asked += name
            when (name) {
                "list_books_recently_opened" -> listOf(good, entry(1, ""), entry(2, "<progress denominator=\"0\" numerator=\"0\"/>"), null, entry(3, "<progress denominator=\"9\" numerator=\"12\"/>"))
                "list_hashes_for_book" -> if (argument == good) listOf("ABC") else listOf("def")
                "latest_open_timestamp" -> listOf(argument + "000")
                else -> error("Never ask for $name")
            }
        }
        assertEquals(listOf(ForeignProgress("abc", 4, 297, 53_000), ForeignProgress("def", 9, 9, 3_000)), reader.progress())
        assertEquals(setOf("list_books_recently_opened", "list_hashes_for_book", "latest_open_timestamp"), asked.toSet())
        assertThrows(IOException::class.java) { FbReader { _, _ -> throw IOException() }.progress() }
    }
}
