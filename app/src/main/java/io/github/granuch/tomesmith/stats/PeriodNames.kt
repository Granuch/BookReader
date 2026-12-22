package io.github.granuch.tomesmith.stats

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The dates of a period in as few words as possible. The year is left out while it is the current one. */
fun nameOf(period: Period, today: LocalDate, locale: Locale): String {
    fun format(pattern: String, date: LocalDate) = DateTimeFormatter.ofPattern(pattern, locale).format(date)
    val last = period.end.minusDays(1)
    val year = if (last.year == today.year) "" else " yyyy"
    return when (period.span) {
        Span.DAY -> format("EEEE, d MMMM$year", period.start)
        Span.WEEK -> when {
            period.start.month == last.month -> format("d", period.start) + "–" + format("d MMMM$year", last)
            else -> format("d MMMM", period.start) + " – " + format("d MMMM$year", last)
        }
        Span.MONTH, Span.CALENDAR -> format("LLLL yyyy", period.start)
        Span.YEAR -> format("yyyy", period.start)
    }
}
