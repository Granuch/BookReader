package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.book.Chapter
import io.github.granuch.tomesmith.data.BookStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingLogicTest {
    @Test fun onlyTheEndOfTheBookIsHundredPercent() {
        assertEquals(0, percentAt(Place(0, Page(0, 500)), 100_000))
        assertEquals(99, percentAt(Place(99_900, Page(99_900, 99_999)), 100_000))
        assertEquals(100, percentAt(Place(99_000, Page(99_000, 100_000)), 100_000))
        // The last page is still there while a jump away from it is on its way.
        assertEquals(10, percentAt(Place(10_000, Page(99_000, 100_000)), 100_000))
        // The product does not fit into an Int.
        assertEquals(50, percentOf(1_000_000_000, 2_000_000_000))
    }

    @Test fun aChosenPercentageIsTheOneThatIsShown() {
        for (length in listOf(1, 7, 99, 100, 101, 12_345, 2_000_000_000)) for (percent in 0..99) {
            val offset = offsetAt(percent, length)
            assertTrue(offset in 0 until length)
            if (length >= 100) assertEquals("$percent of $length", percent, percentOf(offset, length))
        }
        assertEquals(99, offsetAt(100, 100))
    }

    @Test fun theChapterIsTheLastOneThatHasBegun() {
        val list = chapters(10 to 0, 10 to 1, 50 to 1)
        assertEquals(listOf(-1, 1, 1, 2, 2), listOf(9, 10, 49, 50, 500).map { chapterAt(list, it) })
        assertEquals(-1, chapterAt(emptyList(), 5))
        val mixed = chapters(50 to 0, 10 to 0, 30 to 0)
        assertEquals(listOf(-1, 1, 2, 0), listOf(9, 29, 49, 50).map { chapterAt(mixed, it) })
    }

    @Test fun oneStepLeadsBackFromSeveralJumpsInARow() {
        val jumps = JumpHistory()
        assertNull(jumps.back(from = 0))
        jumps.jumped(from = 100)
        jumps.jumped(from = 5_000)
        jumps.jumped(from = 9_000)
        assertEquals(listOf(100), jumps.places)
        assertEquals(100, jumps.back(from = 0))
        assertNull(jumps.back(from = 0))
    }

    @Test fun aPlaceWhereReadingWentOnIsRememberedToo() {
        val jumps = JumpHistory()
        jumps.jumped(from = 100)
        jumps.turned()
        jumps.jumped(from = 5_000)
        assertEquals(5_000, jumps.back(from = 0))
        // From here a new jump does not forget this place.
        jumps.jumped(from = 5_000)
        assertEquals(5_000, jumps.back(from = 0))
        assertEquals(100, jumps.back(from = 0))
    }

    @Test fun goingBackCanBeTakenBack() {
        val jumps = JumpHistory()
        assertNull(jumps.forward(from = 7))
        jumps.jumped(from = 100)
        jumps.turned()
        jumps.jumped(from = 5_000)
        assertEquals(5_000, jumps.back(from = 9_000))
        assertEquals(100, jumps.back(from = 5_000))
        assertEquals(listOf(9_000, 5_000), jumps.ahead)
        assertEquals(5_000, jumps.forward(from = 100))
        assertEquals(9_000, jumps.forward(from = 5_000))
        assertNull(jumps.forward(from = 9_000))
        assertEquals("The way back is there again", listOf(100, 5_000), jumps.places)
        // It survives when Android stops the app.
        jumps.back(from = 9_000)
        val again = JumpHistory(jumps.places, jumps.turns, jumps.ahead)
        assertEquals(9_000, again.forward(from = 5_000))
    }

    @Test fun whoeverReadsOnOrJumpsDoesNotGoForwardAnyMore() {
        val jumps = JumpHistory()
        jumps.jumped(from = 100)
        jumps.back(from = 5_000)
        repeat(3) { jumps.turned() }
        assertEquals("Only a few pages", listOf(5_000), jumps.ahead)
        repeat(3) { jumps.turned() }
        assertEquals(emptyList<Int>(), jumps.ahead)
        jumps.jumped(from = 200)
        jumps.back(from = 5_000)
        jumps.jumped(from = 200)
        assertEquals(emptyList<Int>(), jumps.ahead)
    }

    @Test fun chaptersAreReachedOneByOne() {
        val list = chapters(1_000 to 0, 3_000 to 0, 3_100 to 1, 6_000 to 0)
        fun at(offset: Int, page: Page?) = Place(offset, page).let { chapterBefore(list, it) to chapterAfter(list, it, 9_000) }
        assertEquals("In the middle: first to the beginning of this one", 1_000 to 3_000, at(2_000, Page(2_000, 2_500)))
        assertEquals("At its beginning: to the one before", 0 to 3_000, at(1_000, Page(1_000, 1_500)))
        assertEquals("What is on the page already is not the next one", 1_000 to 6_000, at(3_000, Page(3_000, 3_500)))
        assertEquals(null to 1_000, at(0, Page(0, 500)))
        assertEquals(3_100 to null, at(6_000, Page(6_000, 6_500)))
        // Right after a jump the page is still the one that was left.
        assertEquals(0 to 3_000, at(1_000, Page(7_000, 7_500)))
        assertEquals(0 to 3_000, at(1_000, null))
        assertEquals(null to null, Place(0, Page(0, 10)).let { chapterBefore(emptyList(), it) to chapterAfter(emptyList(), it, 10) })
    }

    @Test fun theWayBackIsOfferedOnlyForAFewPages() {
        val jumps = JumpHistory()
        jumps.jumped(from = 100)
        repeat(4) { jumps.turned() }
        assertTrue(jumps.justJumped)
        jumps.turned()
        assertFalse(jumps.justJumped)
        assertEquals(listOf(100), jumps.places)
    }

    @Test fun aJumpToTheEndDoesNotFinishTheBook() {
        assertEquals(BookStatus.READING, statusAfter(Page(90, 100), 100, BookStatus.READING, turned = false))
        assertEquals(BookStatus.FINISHED, statusAfter(Page(90, 100), 100, BookStatus.FINISHED, turned = false))
        // There is nothing to turn in a book of one page.
        assertEquals(BookStatus.FINISHED, statusAfter(Page(0, 100), 100, BookStatus.PLANNED, turned = false))
    }

    @Test fun readingChangesTheStatus() {
        assertEquals(BookStatus.READING, statusAfter(Page(0, 10), 100, BookStatus.PLANNED, turned = true))
        assertEquals(BookStatus.READING, statusAfter(Page(0, 10), 100, BookStatus.DROPPED, turned = true))
        assertEquals(BookStatus.FINISHED, statusAfter(Page(90, 100), 100, BookStatus.READING, turned = true))
    }

    @Test fun lookingBackInAFinishedBookKeepsItFinished() {
        assertEquals(BookStatus.FINISHED, statusAfter(Page(80, 90), 100, BookStatus.FINISHED, turned = true))
        assertEquals(BookStatus.READING, statusAfter(Page(10, 20), 100, BookStatus.FINISHED, turned = true))
    }

    private fun chapters(vararg places: Pair<Int, Int>) = places.map { (start, depth) -> Chapter("Chapter", start, depth) }

    @Test fun segmentsFollowChapters() {
        assertEquals(listOf(0, 30_000, 60_000), chapterSegments(chapters(0 to 0, 30_000 to 0, 60_000 to 0), 90_000))
        assertEquals(listOf(0), chapterSegments(emptyList(), 90_000))
        assertEquals("Chapters of a comic are only a few pages long", listOf(0, 20, 45), chapterSegments(chapters(1 to 0, 20 to 0, 45 to 0), 60, headingOnly = 0))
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
