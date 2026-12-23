package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.folded
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import kotlin.math.ceil
import kotlin.math.floor

/** The volume that follows a book. [skipped] are the volumes between them that are not in the library. */
data class NextVolume(val book: LibraryBook, val skipped: IntRange? = null)

/** What is offered at the end of [book]. [next] is null when there is nothing to go on with. */
data class EndOfBook(val book: LibraryBook, val next: NextVolume?)

private fun List<LibraryBook>.ofSeries(name: String) = folded(name).let { wanted -> filter { book -> book.series?.let(::folded) == wanted } }

/** The nearest later volume of the same series. The same volume may be there in several formats: then the one of [book] goes first. */
fun nextVolume(book: LibraryBook, books: List<LibraryBook>): NextVolume? {
    val number = book.seriesNumber ?: return null
    val later = books.ofSeries(book.series ?: return null).filter { it.seriesNumber != null && it.seriesNumber > number }
    val next = later.minWithOrNull(compareBy<LibraryBook> { it.seriesNumber }.thenBy { it.format != book.format }.thenByDescending { it.addedAt }) ?: return null
    // Volume 9.5 belongs between 9 and 10, so nothing is missing there.
    val skipped = floor(number).toInt() + 1..<ceil(next.seriesNumber!!).toInt()
    return NextVolume(next, skipped.takeIf { !it.isEmpty() })
}

/**
 * The book that was finished last, when its next volume is still waiting. Only right after the end: when another book
 * was opened since then, that one is what the user wants. The book read last comes first in [books].
 */
fun volumeToOffer(books: List<LibraryBook>): EndOfBook? = books.firstOrNull()?.takeIf { it.status == BookStatus.FINISHED && it.lastReadAt != null }
    ?.let { EndOfBook(it, nextVolume(it, books)) }?.takeIf { it.next?.book?.status == BookStatus.PLANNED }

/** A series with its volumes in order. */
class SeriesDetails(
    val name: String,
    val books: List<LibraryBook>,
    /** A volume counts once, also when it is there in several formats. */
    val volumes: Int,
    val finished: Int,
    /** Whole numbers before the last volume that are not in the library. */
    val missing: List<Int>,
    val readMs: Long,
)

/** Above this a number is a year or a mistake, and the list of what is missing would only be long. */
private const val MOST_VOLUMES = 200

/** [readMs] is the reading time of every book. */
fun seriesDetails(name: String, books: List<LibraryBook>, readMs: Map<Long, Long>): SeriesDetails {
    val own = books.ofSeries(name).sortedWith(compareBy<LibraryBook> { it.seriesNumber ?: Double.MAX_VALUE }.thenBy { folded(it.title) })
    // Without a number every book is a volume of its own.
    val volumes = own.groupBy { it.seriesNumber ?: "book ${it.id}" }.values
    val numbers = own.mapNotNull { it.seriesNumber }
    val last = numbers.maxOrNull()?.let(::floor)?.toInt() ?: 0
    return SeriesDetails(
        name = own.firstOrNull()?.series ?: name,
        books = own,
        volumes = volumes.size,
        finished = volumes.count { volume -> volume.any { it.status == BookStatus.FINISHED } },
        missing = if (last > MOST_VOLUMES) emptyList() else (1..last).filter { it.toDouble() !in numbers },
        readMs = own.sumOf { readMs[it.id] ?: 0 },
    )
}

/** For example "2, 5–7". */
fun rangesOf(numbers: List<Int>): String {
    val ranges = ArrayList<IntRange>()
    for (number in numbers) {
        val last = ranges.lastOrNull()
        if (last != null && last.last + 1 == number) ranges[ranges.lastIndex] = last.first..number else ranges += number..number
    }
    return ranges.joinToString(", ") { if (it.first == it.last) "${it.first}" else "${it.first}\u2013${it.last}" }
}
