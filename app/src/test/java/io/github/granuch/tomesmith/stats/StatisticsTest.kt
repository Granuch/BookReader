package io.github.granuch.tomesmith.stats

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.ReadTime
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class StatisticsTest {
    private val tuesday = LocalDate.of(2026, 12, 22)
    private val books = listOf(1L, 2L, 3L).map { LibraryBook(it, "Book $it", null, null, BookFormat.FB2, BookStatus.READING, 0, null, null, null) }

    private fun time(day: Int, hour: Int, minutes: Int, book: Long = 1, zone: String = "Europe/Kyiv", minute: Int = 0) =
        ReadTime(book, zone, LocalDateTime.of(2026, 12, day, hour, minute).atZone(ZoneId.of(zone)).toInstant().toEpochMilli(), minutes * 60_000L)

    private fun of(vararg times: ReadTime, firstDay: DayOfWeek = DayOfWeek.MONDAY) = statistics(times.toList(), books, tuesday, firstDay)

    private fun minutes(ms: Long) = (ms / 60_000).toInt()

    @Test fun sumsTodayTheWeekAndEverything() {
        val result = of(time(22, 21, 10), time(22, 23, 5, minute = 45), time(21, 0, 20), time(20, 23, 40, minute = 45))
        assertEquals(15, minutes(result.todayMs))
        assertEquals(35, minutes(result.weekMs))
        assertEquals(75, minutes(result.totalMs))
        assertEquals(listOf(20, 15, 0, 0, 0, 0, 0), result.week.map { minutes(it.readMs) })
        assertEquals(LocalDate.of(2026, 12, 21), result.week.first().date)
    }

    @Test fun theWeekCanBeginOnSunday() {
        val result = of(time(20, 12, 40), time(19, 12, 40), firstDay = DayOfWeek.SUNDAY)
        assertEquals(40, minutes(result.weekMs))
        assertEquals(LocalDate.of(2026, 12, 20), result.week.first().date)
    }

    @Test fun theDayIsTheOneWhereTheReadingHappened() {
        // Late evening in New York is already the next day in Kyiv.
        assertEquals(10, minutes(of(time(22, 23, 10, zone = "America/New_York")).todayMs))
        // India differs from UTC by half an hour.
        assertEquals(10, minutes(of(time(22, 0, 10, zone = "Asia/Kolkata", minute = 15)).todayMs))
    }

    @Test fun booksAreSortedByTimeAndUnreadOnesAreLeftOut() {
        val result = of(time(1, 12, 10), time(2, 12, 30, book = 2), time(3, 12, 5))
        assertEquals(listOf(2L to 30, 1L to 15), result.books.map { it.book.id to minutes(it.readMs) })
    }
}
