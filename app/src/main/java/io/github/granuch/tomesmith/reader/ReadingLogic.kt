package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.book.Chapter
import io.github.granuch.tomesmith.data.BookStatus

/** The text on one screen: characters from [start] up to, but not including, [end]. */
data class Page(val start: Int, val end: Int)

/**
 * Where the reader is. [offset] is the exact character: the start of the page after a turn, but after
 * a jump or with another font it may be in the middle of [page], which is null until it is shown.
 */
data class Place(
    val offset: Int = 0,
    val page: Page? = null,
    /** Where the last jump began, if there is something to return to. */
    val returnTo: Int? = null,
    /** The place that was left by going back a moment ago. */
    val forwardTo: Int? = null,
    /** Whether the jump was a moment ago, so that the way back should be at hand. */
    val justJumped: Boolean = false,
)

/** Rounded down; 100 only when the end of the book is on the screen. */
fun percentAt(place: Place, length: Int): Int = when {
    place.page != null && place.page.end >= length && place.offset >= place.page.start -> 100
    else -> percentOf(place.offset, length)
}

/** How much of the book lies before the character [offset]. */
fun percentOf(offset: Int, length: Int): Int = (offset * 100L / length).toInt().coerceIn(0, 99)

/** The first character with this percentage; the last one of the book for 100. */
fun offsetAt(percent: Int, length: Int): Int = ((percent * length.toLong() + 99) / 100).toInt().coerceIn(0, length - 1)

/** Index of the chapter with the character [offset], or -1 before the first one. The contents of a PDF may be in any order. */
fun chapterAt(chapters: List<Chapter>, offset: Int): Int {
    val start = chapters.maxOfOrNull { if (it.start <= offset) it.start else -1 } ?: -1
    return if (start < 0) -1 else chapters.indexOfLast { it.start == start }
}

/** The page of [place] if it is really there. Right after a jump it is still the old one. */
private fun pageOf(place: Place): Page? = place.page?.takeIf { place.offset in it.start until it.end }

/** The beginning of the chapter, or of the one before when this one begins on the page. Null at the beginning of the book. */
fun chapterBefore(chapters: List<Chapter>, place: Place): Int? {
    val from = pageOf(place)?.start ?: place.offset
    return (chapters.map { it.start } + 0).filter { it < from }.maxOrNull()
}

/** The next chapter that does not begin on the page already. */
fun chapterAfter(chapters: List<Chapter>, place: Place, length: Int): Int? {
    val from = pageOf(place)?.end ?: (place.offset + 1)
    return chapters.map { it.start }.filter { it in from until length }.minOrNull()
}

/**
 * Remembers where jumps began. Looking through several places in a row counts as one jump, so that a
 * single step leads back to where the reading was interrupted.
 */
class JumpHistory(places: List<Int> = emptyList(), turns: Int = 0, ahead: List<Int> = emptyList()) {
    private val list = ArrayList(places)
    private val left = ArrayList(ahead)

    /** Pages turned since the last jump. */
    var turns = turns
        private set

    val places: List<Int> get() = list

    /** The places that were left by going back, the next one last. Whoever jumps or reads on does not need them any more. */
    val ahead: List<Int> get() = left
    val justJumped: Boolean get() = turns < 5

    fun jumped(from: Int) {
        if ((list.isEmpty() || turns > 0) && list.lastOrNull() != from) list += from
        if (list.size > 20) list.removeAt(0)
        left.clear()
        turns = 0
    }

    fun turned() {
        turns++
        if (!justJumped) left.clear()
    }

    fun back(from: Int): Int? = move(list, left, from)

    fun forward(from: Int): Int? = move(left, list, from)

    private fun move(source: MutableList<Int>, target: MutableList<Int>, from: Int): Int? {
        // Another jump from the place reached now has to be remembered.
        turns = 1
        return source.removeLastOrNull()?.also { target += from }
    }
}

/**
 * The status of a book after [page] was shown. Only somebody who has [turned] to the last page has
 * finished the book; a jump there is just a look.
 */
fun statusAfter(page: Page, length: Int, status: BookStatus, turned: Boolean): BookStatus = when {
    page.end >= length && (turned || page.start == 0) -> BookStatus.FINISHED
    // Looking something up near the end is not reading again, but going back to the first half is.
    status == BookStatus.FINISHED && page.start >= length / 2 -> BookStatus.FINISHED
    else -> BookStatus.READING
}

private const val MAX_SEGMENTS = 60
private const val HEADING_ONLY = 200

/**
 * Where the segments of the progress bar begin. The first one always begins at 0. A heading that is
 * directly followed by another one, like "Part 1" before "Chapter 1", does not count. When there are
 * too many chapters to tell apart, only the top level is used, and after that a single segment.
 * [headingOnly] is the length up to which there is no more than a heading; a book of pages has none.
 */
fun chapterSegments(chapters: List<Chapter>, length: Int, headingOnly: Int = HEADING_ONLY): List<Int> {
    for (list in listOf(chapters, chapters.filter { it.depth == 0 })) {
        val starts = list.map { it.start }.filter { it < length }.distinct().sorted()
        val kept = starts.filterIndexed { i, start -> i == starts.lastIndex || starts[i + 1] - start > headingOnly }
        if (kept.size in 1..MAX_SEGMENTS) {
            // A short text before the first chapter, such as an epigraph, belongs to that chapter.
            return if (kept.first() <= length / 50) listOf(0) + kept.drop(1) else listOf(0) + kept
        }
    }
    return listOf(0)
}

/** Where the segment with the character [offset] ends. */
fun segmentEnd(segments: List<Int>, offset: Int, length: Int): Int = segments.firstOrNull { it > offset } ?: length

/** Index of the segment with the character [offset]. */
fun segmentAt(segments: List<Int>, offset: Int): Int = segments.indexOfLast { it <= offset }.coerceAtLeast(0)
