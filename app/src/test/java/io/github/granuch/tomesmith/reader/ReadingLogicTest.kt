package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.book.Chapter
import io.github.granuch.tomesmith.data.BookStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingLogicTest {
    @Test fun onlyTheEndOfTheBookIsHundredPercent() {
        assertEquals(0, percentAt(Page(0, 500), 100_000))
        assertEquals(99, percentAt(Page(99_900, 99_999), 100_000))
        assertEquals(100, percentAt(Page(99_000, 100_000), 100_000))
        // The product does not fit into an Int.
        assertEquals(50, percentAt(Page(1_000_000_000, 1_000_000_500), 2_000_000_000))
    }

    @Test fun readingChangesTheStatus() {
        assertEquals(BookStatus.READING, statusAfter(Page(0, 10), 100, BookStatus.PLANNED))
        assertEquals(BookStatus.READING, statusAfter(Page(0, 10), 100, BookStatus.DROPPED))
        assertEquals(BookStatus.FINISHED, statusAfter(Page(90, 100), 100, BookStatus.READING))
    }

    @Test fun lookingBackInAFinishedBookKeepsItFinished() {
        assertEquals(BookStatus.FINISHED, statusAfter(Page(80, 90), 100, BookStatus.FINISHED))
        assertEquals(BookStatus.READING, statusAfter(Page(10, 20), 100, BookStatus.FINISHED))
    }

    private fun chapters(vararg places: Pair<Int, Int>) = places.map { (start, depth) -> Chapter("Chapter", start, depth) }

    @Test fun segmentsFollowChapters() {
        assertEquals(listOf(0, 30_000, 60_000), chapterSegments(chapters(0 to 0, 30_000 to 0, 60_000 to 0), 90_000))
        assertEquals(listOf(0), chapterSegments(emptyList(), 90_000))
    }

    @Test fun headingBeforeAnotherHeadingIsNotAChapter() {
        // Part 1, chapter 1, chapter 2, part 2, chapter 3.
        val list = chapters(0 to 0, 8 to 1, 30_000 to 1, 60_000 to 0, 60_009 to 1)
        assertEquals(listOf(0, 30_000, 60_009), chapterSegments(list, 90_000))
    }

    @Test fun longTextBeforeTheFirstChapterIsASegment() {
        assertEquals(listOf(0, 50_000), chapterSegments(chapters(1_000 to 0, 50_000 to 0), 90_000))
        assertEquals(listOf(0, 20_000, 50_000), chapterSegments(chapters(20_000 to 0, 50_000 to 0), 90_000))
    }

    @Test fun tooManyChaptersFallBackToTheTopLevel() {
        val small = List(100) { it * 1_000 to if (it % 25 == 0) 0 else 1 }
        assertEquals(listOf(0, 25_000, 50_000, 75_000), chapterSegments(chapters(*small.toTypedArray()), 100_000))
        val flat = List(100) { it * 1_000 to 0 }
        assertEquals(listOf(0), chapterSegments(chapters(*flat.toTypedArray()), 100_000))
    }

    @Test fun segmentIsFoundByOffset() {
        val segments = listOf(0, 100, 200)
        assertEquals(listOf(0, 0, 1, 2), listOf(0, 99, 100, 5_000).map { segmentAt(segments, it) })
    }
}
