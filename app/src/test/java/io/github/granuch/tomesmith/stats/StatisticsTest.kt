package io.github.granuch.tomesmith.stats

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookFinishEntity
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.ReadTime
import io.github.granuch.tomesmith.data.SessionTime
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatisticsTest {
    private val tuesday = LocalDate.of(2026, 12, 22)
    private val books = listOf(1L, 2L, 3L).map { LibraryBook(it, "Book $it", null, null, BookFormat.FB2, BookStatus.READING, 0, null, null, null) }

    private fun at(month: Int, day: Int, hour: Int, minute: Int, zone: String) = LocalDateTime.of(2026, month, day, hour, minute).atZone(ZoneId.of(zone)).toInstant().toEpochMilli()

    private fun time(day: Int, hour: Int, minutes: Int, book: Long = 1, zone: String = "Europe/Kyiv", minute: Int = 0, month: Int = 12) =
        ReadTime(book, zone, at(month, day, hour, minute, zone), minutes * 60_000L)

    private fun of(span: Span, vararg times: ReadTime, date: LocalDate = tuesday, firstDay: DayOfWeek = DayOfWeek.MONDAY) =
        History(times.toList(), books, emptyList()).statistics(periodOf(span, date, firstDay), tuesday)

    @Test fun finishedBooksBelongToTheirLocalDay() {
        fun finish(id: Long, book: Long, month: Int, day: Int, hour: Int, zone: String = "Europe/Kyiv") = BookFinishEntity(id, book, at(month, day, hour, 0, zone), zone)
        // The last one happened in January by the clock in Kyiv, but not where the user was.
        val finishes = listOf(finish(1, 2, 12, 5, 20), finish(2, 1, 11, 30, 23), finish(3, 1, 12, 31, 23, "America/New_York"), finish(4, 9, 12, 6, 9))
        val history = History(emptyList(), books, emptyList(), finishes = finishes)
        fun of(span: Span) = history.statistics(periodOf(span, tuesday, DayOfWeek.MONDAY), tuesday).finished.map { it.book.id to it.date.dayOfYear }
        assertEquals(listOf(2L to 339, 1L to 365), of(Span.MONTH))
        assertEquals("A book that was read twice is there twice", listOf(1L, 2L, 1L), of(Span.YEAR).map { it.first })
        assertEquals(emptyList<Any>(), of(Span.WEEK))
        assertEquals("Earlier months can be reached", LocalDate.of(2026, 11, 30), history.firstDay)
    }

    private fun minutes(ms: Long) = (ms / 60_000).toInt()

    @Test fun aWeekHasItsDaysAndNothingElse() {
        val result = of(Span.WEEK, time(22, 21, 10), time(22, 23, 5, minute = 45), time(21, 0, 20), time(20, 23, 40, minute = 45))
        assertEquals(35, minutes(result.readMs))
        assertEquals(listOf(20, 15, 0, 0, 0, 0, 0), result.days.map { minutes(it.readMs) })
        assertEquals(LocalDate.of(2026, 12, 21), result.days.first().date)
        assertEquals(17, minutes(result.perReadingDayMs))
        assertEquals("Only days that have begun can have a book", 2 to 2, result.readingDays to result.pastDays)
        assertEquals("21:00 is the 84th quarter", listOf(84, 95), result.days[1].quarters.indices.filter { result.days[1].quarters[it] > 0 })
    }

    @Test fun everyPeriodHasItsOwnSpeed() {
        fun read(day: Int, length: Long) = time(day, 12, 10).copy(length = length, paceMs = 20 * 60_000L)
        val times = arrayOf(read(22, 24_000), read(21, 36_000), time(14, 12, 60))
        assertEquals(listOf(200, 250), listOf(Span.DAY, Span.WEEK).map { of(it, *times).wordsPerMinute })
        assertNull(of(Span.DAY, *times, date = LocalDate.of(2026, 12, 14)).wordsPerMinute)
    }

    @Test fun theWeekCanBeginOnSunday() {
        val result = of(Span.WEEK, time(20, 12, 40), time(19, 12, 40), firstDay = DayOfWeek.SUNDAY)
        assertEquals(40, minutes(result.readMs))
        assertEquals(LocalDate.of(2026, 12, 20), result.period.start)
    }

    @Test fun theDayIsTheOneWhereTheReadingHappened() {
        // Late evening in New York is already the next day in Kyiv.
        assertEquals(10, minutes(of(Span.DAY, time(22, 23, 10, zone = "America/New_York")).readMs))
        // India differs from UTC by half an hour.
        assertEquals(10, minutes(of(Span.DAY, time(22, 0, 10, zone = "Asia/Kolkata", minute = 15)).readMs))
    }

    @Test fun aMonthHasABarForEveryDayAndAYearForEveryMonth() {
        val times = arrayOf(time(1, 12, 10), time(31, 12, 20), time(30, 12, 5, month = 11))
        val month = of(Span.MONTH, *times)
        assertEquals(31, month.bars.size)
        assertEquals(listOf(10, 20), listOf(month.bars.first(), month.bars.last()).map { minutes(it.readMs) })
        assertEquals(30, minutes(month.readMs))
        val year = of(Span.YEAR, *times)
        assertEquals(listOf(5, 30), year.bars.takeLast(2).map { minutes(it.readMs) })
        assertEquals(12, year.bars.size)
        assertEquals(35, minutes(year.hours[12]))
        assertEquals(356, year.pastDays)
    }

    @Test fun theCalendarHasTheBooksOfEveryDay() {
        val result = of(Span.CALENDAR, time(1, 12, 10), time(1, 14, 30, book = 2), time(1, 20, 5), time(31, 12, 20))
        assertEquals(31, result.calendar.size)
        assertEquals(listOf(2L to 30, 1L to 15), result.calendar.first().books.map { it.book.id to minutes(it.readMs) })
        assertEquals(0L to 0, result.calendar[1].let { it.readMs to it.books.size })
        // December 2026 begins on a Tuesday.
        fun shape(firstDay: DayOfWeek) = weeksOf(result.calendar, firstDay).let { weeks -> Triple(weeks.size, weeks.first().count { it == null }, weeks.last().count { it == null }) }
        assertEquals(Triple(5, 1, 3), shape(DayOfWeek.MONDAY))
        assertEquals(Triple(5, 2, 2), shape(DayOfWeek.SUNDAY))
        assertEquals(Triple(5, 0, 4), shape(DayOfWeek.TUESDAY))
    }

    @Test fun booksAreSortedByTimeAndUnreadOnesAreLeftOut() {
        val result = of(Span.MONTH, time(1, 12, 10), time(2, 12, 30, book = 2), time(3, 12, 5), time(3, 12, 90, book = 3, month = 11))
        assertEquals(listOf(2L to 30, 1L to 15), result.books.map { it.book.id to minutes(it.readMs) })
    }

    @Test fun sessionsAreInOrderOnADayAndTheLongestOtherwise() {
        fun session(id: Long, day: Int, hour: Int, minutes: Int, book: Long = 1) = SessionTime(id, book, "Europe/Kyiv", at(12, day, hour, 0, "Europe/Kyiv"), minutes * 60_000L)
        val history = History(emptyList(), books, listOf(session(1, 22, 21, 50), session(2, 22, 8, 10), session(3, 21, 9, 70), session(4, 21, 12, 5), session(5, 21, 13, 60, book = 99)))
        fun ids(span: Span) = history.statistics(periodOf(span, tuesday, DayOfWeek.MONDAY), tuesday).sessions.map { it.id }
        assertEquals(listOf(2L, 1L), ids(Span.DAY))
        assertEquals("Without the book that nobody knows", listOf(3L, 1L, 2L), ids(Span.WEEK))
    }

    @Test fun theWayGoesBackToTheFirstDayAndNotIntoTheFuture() {
        val times = arrayOf(time(1, 12, 10))
        assertFalse(of(Span.WEEK, *times).hasLater)
        assertTrue(of(Span.WEEK, *times).hasEarlier)
        val first = of(Span.WEEK, *times, date = LocalDate.of(2026, 12, 1))
        assertEquals(LocalDate.of(2026, 11, 30), first.period.start)
        assertFalse(first.hasEarlier)
        assertTrue(first.hasLater)
        assertEquals(7, first.pastDays)
        assertNull(History(emptyList(), books, emptyList()).firstDay)
        // From the last day of January to the shorter February.
        assertEquals(LocalDate.of(2026, 2, 1), periodOf(Span.MONTH, LocalDate.of(2026, 1, 31), DayOfWeek.MONDAY).moved(1))
    }

    @Test fun namesOfPeriods() {
        fun name(span: Span, date: LocalDate) = nameOf(periodOf(span, date, DayOfWeek.MONDAY), tuesday, Locale.ENGLISH)
        assertEquals("Monday, 21 December", name(Span.DAY, LocalDate.of(2026, 12, 21)))
        assertEquals("21–27 December", name(Span.WEEK, tuesday))
        assertEquals("30 November – 6 December", name(Span.WEEK, LocalDate.of(2026, 12, 1)))
        assertEquals("29 December – 4 January", name(Span.WEEK, LocalDate.of(2026, 1, 1)))
        assertEquals("22–28 December 2025", name(Span.WEEK, LocalDate.of(2025, 12, 24)))
        assertEquals("December 2026", name(Span.MONTH, tuesday))
        assertEquals("2026", name(Span.YEAR, tuesday))
    }
}
