package io.github.granuch.tomesmith.stats

import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.ReadTime
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

data class DayTime(val date: LocalDate, val readMs: Long)

data class BookTime(val book: LibraryBook, val readMs: Long)

data class Statistics(
    val todayMs: Long,
    val weekMs: Long,
    val totalMs: Long,
    val today: LocalDate,
    /** Always seven days, from the first day of the current week. */
    val week: List<DayTime>,
    /** The book with the most time comes first. */
    val books: List<BookTime>,
)

/** A day is the calendar day in the place where the reading happened. */
fun statistics(times: List<ReadTime>, books: List<LibraryBook>, today: LocalDate, firstDay: DayOfWeek): Statistics {
    val zones = HashMap<String, ZoneId>()
    val days = HashMap<LocalDate, Long>()
    val perBook = HashMap<Long, Long>()
    for (time in times) {
        val zone = zones.getOrPut(time.zone) { ZoneId.of(time.zone) }
        days.merge(Instant.ofEpochMilli(time.startedAt).atZone(zone).toLocalDate(), time.readMs, Long::plus)
        perBook.merge(time.bookId, time.readMs, Long::plus)
    }
    val start = today.with(TemporalAdjusters.previousOrSame(firstDay))
    val week = List(7) { start.plusDays(it.toLong()) }.map { DayTime(it, days[it] ?: 0) }
    return Statistics(
        todayMs = days[today] ?: 0,
        weekMs = week.sumOf { it.readMs },
        totalMs = times.sumOf { it.readMs },
        today = today,
        week = week,
        books = books.mapNotNull { book -> perBook[book.id]?.let { BookTime(book, it) } }.sortedByDescending { it.readMs },
    )
}
