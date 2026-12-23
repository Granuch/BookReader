package io.github.granuch.tomesmith.stats

import io.github.granuch.tomesmith.data.BookFinishEntity
import io.github.granuch.tomesmith.data.BookPace
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.ReadTime
import io.github.granuch.tomesmith.data.SessionTime
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** [CALENDAR] is a month as well, with the books of every day. */
enum class Span { DAY, WEEK, MONTH, YEAR, CALENDAR }

/** Days from [start] up to, but not including, [end]. */
data class Period(val span: Span, val start: LocalDate, val end: LocalDate) {
    operator fun contains(date: LocalDate): Boolean = date >= start && date < end

    val days: Int get() = (end.toEpochDay() - start.toEpochDay()).toInt()
}

/** The day, week, month or year with [date] in it. */
fun periodOf(span: Span, date: LocalDate, firstDay: DayOfWeek): Period = when (span) {
    Span.DAY -> Period(span, date, date.plusDays(1))
    Span.WEEK -> date.with(TemporalAdjusters.previousOrSame(firstDay)).let { Period(span, it, it.plusWeeks(1)) }
    Span.MONTH, Span.CALENDAR -> date.withDayOfMonth(1).let { Period(span, it, it.plusMonths(1)) }
    Span.YEAR -> date.withDayOfYear(1).let { Period(span, it, it.plusYears(1)) }
}

/** A day in the period that is [steps] later, or earlier when it is below 0. */
fun Period.moved(steps: Int): LocalDate = when (span) {
    Span.DAY -> start.plusDays(steps.toLong())
    Span.WEEK -> start.plusWeeks(steps.toLong())
    Span.MONTH, Span.CALENDAR -> start.plusMonths(steps.toLong())
    Span.YEAR -> start.plusYears(steps.toLong())
}

const val QUARTERS = 96

/** Reading within one quarter of an hour, in the local time of the place where it happened. */
class Moment(val bookId: Long, val date: LocalDate, val quarter: Int, val readMs: Long, val length: Long = 0, val paceMs: Long = 0)

/** Reading without a long break. */
data class Session(val id: Long, val book: LibraryBook, val start: LocalDateTime, val readMs: Long)

/** [leftMs] and [finish] are null while nobody can say. */
data class CurrentBook(val book: LibraryBook, val leftMs: Long?, val finish: LocalDate?)

data class BookTime(val book: LibraryBook, val readMs: Long)

/** A book that was read to the end. */
data class FinishedBook(val book: LibraryBook, val date: LocalDate)

/** Everything that was ever read. */
class History(
    times: List<ReadTime>,
    books: List<LibraryBook>,
    sessions: List<SessionTime>,
    private val paces: List<BookPace> = emptyList(),
    finishes: List<BookFinishEntity> = emptyList(),
) {
    private val zones = HashMap<String, ZoneId>()
    private val byId = books.associateBy { it.id }

    private fun local(time: Long, zone: String): LocalDateTime = Instant.ofEpochMilli(time).atZone(zones.getOrPut(zone) { ZoneId.of(zone) }).toLocalDateTime()

    val moments: List<Moment> = times.map { time ->
        val at = local(time.startedAt, time.zone)
        Moment(time.bookId, at.toLocalDate(), at.hour * 4 + at.minute / 15, time.readMs, time.length, time.paceMs)
    }
    val sessions: List<Session> = sessions.mapNotNull { session -> byId[session.bookId]?.let { Session(session.id, it, local(session.startedAt, session.zone), session.readMs) } }
    val totalMs: Long = moments.sumOf { it.readMs }

    /** In the order of time. A book that was read again is there again. */
    val finished: List<FinishedBook> = finishes.sortedBy { it.finishedAt }.mapNotNull { finish -> byId[finish.bookId]?.let { FinishedBook(it, local(finish.finishedAt, finish.zone).toLocalDate()) } }

    /** The first day with a book, or null when nothing was read yet. */
    val firstDay: LocalDate? = (moments.map { it.date } + finished.map { it.date }).minOrNull()

    /** The five books that were read last and are not over yet. */
    fun current(today: LocalDate): List<CurrentBook> = byId.values
        .filter { it.status == BookStatus.READING && it.lastReadAt != null && it.length != null }
        .sortedByDescending { it.lastReadAt }
        .take(5)
        .map { book ->
            val left = speedOf(book.id, book.format, paces)?.timeFor(book.length!! - (book.charOffset ?: 0))
            val days = moments.filter { it.bookId == book.id }.groupBy { it.date }.mapValues { (_, all) -> all.sumOf(Moment::readMs) }
            CurrentBook(book, left, left?.let { finishDay(it, days, today) })
        }

    fun wordsPerMinute(moments: List<Moment>): Int? = wordsPerMinute(moments, byId)

    /** The book with the most time comes first. */
    fun books(moments: List<Moment>): List<BookTime> =
        moments.groupBy { it.bookId }.mapNotNull { (id, all) -> byId[id]?.let { BookTime(it, all.sumOf(Moment::readMs)) } }.sortedByDescending { it.readMs }
}

/** What was read on one day; [quarters] are its 96 quarters of an hour. */
class DayTime(val date: LocalDate, val readMs: Long, val quarters: LongArray)

/** A day with its books, the one with the most time first. */
class CalendarDay(val date: LocalDate, val readMs: Long, val books: List<BookTime>)

/** One bar of a chart: a day of a month or a month of a year. */
data class Bar(val start: LocalDateTime, val readMs: Long)

class PeriodStatistics(
    val period: Period,
    val today: LocalDate,
    val readMs: Long,
    val readingDays: Int,
    /** Days of the period that have begun; the others cannot have a book yet. */
    val pastDays: Int,
    /** For a day and a week. */
    val days: List<DayTime>,
    /** For a month and a year. */
    val bars: List<Bar>,
    /** Reading time in each hour of the day, from midnight. */
    val hours: List<Long>,
    val books: List<BookTime>,
    /** All sessions of a day in their order, and the three longest ones of a longer period. */
    val sessions: List<Session>,
    val hasEarlier: Boolean,
    /** Only for the calendar. */
    val calendar: List<CalendarDay> = emptyList(),
    /** The day that begins a week. */
    val firstDay: DayOfWeek = DayOfWeek.MONDAY,
    /** An estimate; null while there is little to say. */
    val wordsPerMinute: Int? = null,
    /** For a month and a year. */
    val finished: List<FinishedBook> = emptyList(),
) {
    val hasLater: Boolean get() = period.end <= today
    val perReadingDayMs: Long get() = if (readingDays == 0) 0 else readMs / readingDays
}

fun History.statistics(period: Period, today: LocalDate, firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY): PeriodStatistics {
    val inside = moments.filter { it.date in period }
    val byDate = inside.groupBy { it.date }
    val sessions = sessions.filter { it.start.toLocalDate() in period }
    return PeriodStatistics(
        period = period,
        today = today,
        readMs = inside.sumOf { it.readMs },
        readingDays = byDate.size,
        pastDays = (today.toEpochDay() - period.start.toEpochDay() + 1).coerceIn(0, period.days.toLong()).toInt(),
        days = if (period.span == Span.DAY || period.span == Span.WEEK) {
            List(period.days) { period.start.plusDays(it.toLong()) }.map { date ->
                val quarters = LongArray(QUARTERS)
                byDate[date].orEmpty().forEach { quarters[it.quarter] += it.readMs }
                DayTime(date, quarters.sum(), quarters)
            }
        } else {
            emptyList()
        },
        bars = when (period.span) {
            Span.DAY, Span.WEEK, Span.CALENDAR -> emptyList()
            Span.MONTH -> List(period.days) { period.start.plusDays(it.toLong()) }.map { date -> Bar(date.atStartOfDay(), byDate[date].orEmpty().sumOf { it.readMs }) }
            Span.YEAR -> {
                val months = inside.groupBy { it.date.monthValue }
                List(12) { Bar(period.start.plusMonths(it.toLong()).atStartOfDay(), months[it + 1].orEmpty().sumOf(Moment::readMs)) }
            }
        },
        hours = LongArray(24).also { hours -> inside.forEach { hours[it.quarter / 4] += it.readMs } }.asList(),
        books = books(inside),
        sessions = if (period.span == Span.DAY) sessions.sortedBy { it.start } else sessions.sortedByDescending { it.readMs }.take(3),
        hasEarlier = firstDay?.let { it < period.start } == true,
        calendar = if (period.span == Span.CALENDAR) {
            List(period.days) { period.start.plusDays(it.toLong()) }.map { date -> byDate[date].orEmpty().let { all -> CalendarDay(date, all.sumOf { it.readMs }, books(all)) } }
        } else {
            emptyList()
        },
        firstDay = firstDayOfWeek,
        wordsPerMinute = wordsPerMinute(inside),
        finished = if (period.span == Span.MONTH || period.span == Span.YEAR) finished.filter { it.date in period } else emptyList(),
    )
}
