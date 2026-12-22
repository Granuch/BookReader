package io.github.granuch.tomesmith.stats

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookPace
import java.time.LocalDate
import kotlin.math.ceil

/** With less reading than this a speed is an accident. */
private const val ENOUGH_MS = 10 * 60_000L

/** Longer than a year ahead nobody can say anything. */
private const val FARTHEST_DAYS = 366

/** Characters per minute, and pages per minute for a PDF. */
@JvmInline
value class Speed(val perMinute: Double) {
    /** How long it takes to read [length]. */
    fun timeFor(length: Int): Long = (length.coerceAtLeast(0) / perMinute * 60_000).toLong()
}

/**
 * The speed in this book, or the usual one while there is little data. Pages of a PDF and characters
 * are never mixed. Null when nobody knows yet.
 */
fun speedOf(bookId: Long, isPdf: Boolean, paces: List<BookPace>): Speed? {
    val same = paces.filter { (it.format == BookFormat.PDF) == isPdf }
    fun speed(paces: List<BookPace>): Speed? {
        val ms = paces.sumOf { it.readMs }
        val length = paces.sumOf { it.length }
        return if (ms < ENOUGH_MS || length <= 0) null else Speed(length / (ms / 60_000.0))
    }
    return speed(same.filter { it.bookId == bookId }) ?: speed(same)
}

/**
 * The day when [leftMs] of reading are over, if it goes on as in the last two weeks. [days] are the
 * reading times of this book by day. Null when it was not read lately or would take too long.
 */
fun finishDay(leftMs: Long, days: Map<LocalDate, Long>, today: LocalDate): LocalDate? {
    val from = today.minusDays(13)
    val recent = days.filterKeys { it in from..today }
    // A book that was begun three days ago has only three days to look at.
    val first = recent.keys.minOrNull() ?: return null
    val perDay = recent.values.sum().toDouble() / (today.toEpochDay() - first.toEpochDay() + 1)
    if (perDay <= 0) return null
    val more = ceil(leftMs / perDay)
    // What is left for today may still be read today.
    return if (more > FARTHEST_DAYS) null else today.plusDays((more.toLong() - 1).coerceAtLeast(0))
}
