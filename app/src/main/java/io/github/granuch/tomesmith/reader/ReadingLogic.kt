package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.book.Chapter
import io.github.granuch.tomesmith.data.BookStatus

/** The text on one screen: characters from [start] up to, but not including, [end]. */
data class Page(val start: Int, val end: Int)

/** Rounded down; 100 only when the end of the book is on the screen. */
fun percentAt(page: Page, length: Int): Int = when {
    page.end >= length -> 100
    else -> (page.start * 100L / length).toInt().coerceIn(0, 99)
}

/** The status of a book after [page] was shown. */
fun statusAfter(page: Page, length: Int, status: BookStatus): BookStatus = when {
    page.end >= length -> BookStatus.FINISHED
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
 */
fun chapterSegments(chapters: List<Chapter>, length: Int): List<Int> {
    for (list in listOf(chapters, chapters.filter { it.depth == 0 })) {
        val starts = list.map { it.start }.filter { it < length }.distinct().sorted()
        val kept = starts.filterIndexed { i, start -> i == starts.lastIndex || starts[i + 1] - start > HEADING_ONLY }
        if (kept.size in 1..MAX_SEGMENTS) {
            // A short text before the first chapter, such as an epigraph, belongs to that chapter.
            return if (kept.first() <= length / 50) listOf(0) + kept.drop(1) else listOf(0) + kept
        }
    }
    return listOf(0)
}

/** Index of the segment with the character [offset]. */
fun segmentAt(segments: List<Int>, offset: Int): Int = segments.indexOfLast { it <= offset }.coerceAtLeast(0)
