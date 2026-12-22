package io.github.granuch.tomesmith.stats

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookPace
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.reader.segmentEnd
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForecastTest {
    private val today = LocalDate.of(2026, 12, 22)

    private fun pace(book: Long, minutes: Int, length: Long, format: BookFormat = BookFormat.EPUB) = BookPace(book, format, length, minutes * 60_000L)

    @Test fun theSpeedInThisBookWinsWhenThereIsEnoughOfIt() {
        val paces = listOf(pace(1, 20, 20_000), pace(2, 100, 200_000), pace(3, 5, 50_000))
        assertEquals(1000.0, speedOf(1, BookFormat.FB2, paces)!!.perMinute, 0.01)
        // Five minutes say little, so the usual speed of all books is taken.
        assertEquals(270_000 / 125.0, speedOf(3, BookFormat.FB2, paces)!!.perMinute, 0.01)
        assertNull(speedOf(3, BookFormat.FB2, listOf(pace(3, 5, 50_000))))
        assertEquals(30 * 60_000L, Speed(1000.0).timeFor(30_000))
    }

    @Test fun pagesAndCharactersAreNotMixed() {
        val paces = listOf(pace(1, 60, 60_000), pace(2, 30, 15, BookFormat.PDF), pace(3, 20, 100, BookFormat.CBZ))
        assertEquals(0.5, speedOf(9, BookFormat.PDF, paces)!!.perMinute, 0.001)
        assertEquals("A page of a comic is not a page of a PDF", 5.0, speedOf(9, BookFormat.CBZ, paces)!!.perMinute, 0.001)
        assertEquals("All texts are read in characters", 1000.0, speedOf(9, BookFormat.TXT, paces)!!.perMinute, 0.001)
        assertNull(speedOf(9, BookFormat.PDF, paces.take(1)))
    }

    private fun days(vararg minutes: Pair<Int, Int>) = minutes.associate { (ago, m) -> today.minusDays(ago.toLong()) to m * 60_000L }

    private fun finish(left: Int, vararg minutes: Pair<Int, Int>) = finishDay(left * 60_000L, days(*minutes), today)?.let { (it.toEpochDay() - today.toEpochDay()).toInt() }

    @Test fun theLastDayFollowsFromTheLastTwoWeeks() {
        assertEquals("30 minutes a day", 3, finish(120, 0 to 30, 1 to 30))
        // Days without the book count as well: 60 minutes in 4 days.
        assertEquals(3, finish(60, 3 to 60))
        assertEquals("Today is enough", 0, finish(10, 0 to 30))
        assertNull("Not read lately", finish(60, 20 to 300))
        assertNull("Too far away", finish(60_000, 13 to 10))
        assertEquals("What was long ago does not count", 5, finish(60, 0 to 10, 40 to 600))
    }

    @Test fun onlyBooksInTheMiddleHaveAForecast() {
        fun book(id: Long, status: BookStatus, offset: Int?, readAt: Long?) = LibraryBook(id, "B$id", null, null, BookFormat.EPUB, status, 0, offset, offset?.let { 100_000 }, readAt)
        val books = listOf(book(1, BookStatus.READING, 40_000, 5), book(2, BookStatus.FINISHED, 99_999, 9), book(3, BookStatus.READING, null, null), book(4, BookStatus.READING, 0, 8))
        val current = History(emptyList(), books, emptyList(), listOf(pace(1, 60, 60_000))).current(today)
        assertEquals(listOf(4L to 100, 1L to 60), current.map { it.book.id to (it.leftMs!! / 60_000).toInt() })
        assertEquals(listOf(null, null), current.map { it.finish })
    }

    @Test fun wordsPerMinuteDependOnTheLanguageAndNotOnPages() {
        fun book(id: Long, language: String?, format: BookFormat = BookFormat.EPUB) = LibraryBook(id, "B", null, null, format, BookStatus.READING, 0, null, null, null, language = language)
        val books = listOf(book(1, "en-GB"), book(2, "ru"), book(3, null), book(4, "en", BookFormat.PDF), book(5, "en", BookFormat.CBZ)).associateBy { it.id }
        fun read(book: Long, minutes: Int, length: Long) = Moment(book, today, 0, 0, length, minutes * 60_000L)
        assertEquals(200, wordsPerMinute(listOf(read(1, 20, 23_000)), books))
        assertEquals(200, wordsPerMinute(listOf(read(2, 20, 26_400)), books))
        assertEquals("Both languages together", 200, wordsPerMinute(listOf(read(1, 10, 11_400), read(2, 10, 13_200)), books))
        assertEquals("Pages are not words", 200, wordsPerMinute(listOf(read(3, 20, 24_000), read(4, 60, 30), read(5, 60, 300)), books))
        assertNull("Too little", wordsPerMinute(listOf(read(1, 9, 9_000), read(4, 60, 30)), books))
        assertNull("A book that nobody knows", wordsPerMinute(listOf(read(9, 60, 90_000)), books))
    }

    @Test fun theEndOfTheChapter() {
        val segments = listOf(0, 100, 250)
        assertEquals(listOf(100, 250, 400), listOf(0, 100, 399).map { segmentEnd(segments, it, 400) })
    }
}
