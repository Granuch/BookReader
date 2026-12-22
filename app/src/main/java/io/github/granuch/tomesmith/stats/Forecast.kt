package io.github.granuch.tomesmith.stats

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.LengthUnit
import io.github.granuch.tomesmith.book.unit
import io.github.granuch.tomesmith.data.BookPace
import io.github.granuch.tomesmith.data.LibraryBook
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.roundToInt

/** With less reading than this a speed is an accident. */
private const val ENOUGH_MS = 10 * 60_000L

/** Longer than a year ahead nobody can say anything. */
private const val FARTHEST_DAYS = 366

/** In the unit of the book: characters or pages per minute. */
@JvmInline
value class Speed(val perMinute: Double) {
    /** How long it takes to read [length]. */
    fun timeFor(length: Int): Long = (length.coerceAtLeast(0) / perMinute * 60_000).toLong()
}

/**
 * The speed in this book of the given [format], or the usual one while there is little data. Only books with
 * the same unit are compared. Null when nobody knows yet.
 */
fun speedOf(bookId: Long, format: BookFormat, paces: List<BookPace>): Speed? {
    val same = paces.filter { it.format.unit == format.unit }
    fun speed(paces: List<BookPace>): Speed? {
        val ms = paces.sumOf { it.readMs }
        val length = paces.sumOf { it.length }
        return if (ms < ENOUGH_MS || length <= 0) null else Speed(length / (ms / 60_000.0))
    }
    return speed(same.filter { it.bookId == bookId }) ?: speed(same)
}

/**
 * How many characters a word takes together with the space and the signs after it, on average. Only characters
 * are recorded, so a number of words is always an estimate.
 */
private fun charactersPerWord(language: String?): Double = when (language?.lowercase()?.take(2)) {
    "en" -> 5.7
    "ru", "uk", "be", "pl", "de" -> 6.6
    else -> 6.0
}

/** Words per minute, or null while there is little to say. Pages of a PDF or a comic do not tell how many words they have. */
fun wordsPerMinute(moments: List<Moment>, books: Map<Long, LibraryBook>): Int? {
    val known = moments.filter { moment -> books[moment.bookId]?.let { it.format.unit == LengthUnit.CHARACTERS } == true }
    val ms = known.sumOf { it.paceMs }
    if (ms < ENOUGH_MS) return null
    val words = known.sumOf { it.length / charactersPerWord(books.getValue(it.bookId).language) } / (ms / 60_000.0)
    // An estimate should not look exact.
    return ((words / 5).roundToInt() * 5).takeIf { it > 0 }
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
