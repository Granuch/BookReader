package io.github.granuch.tomesmith.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadingWindowTest {
    private val window = ReadingWindow()

    /** The screen holds 100 characters. */
    private fun at(start: Int, jumped: Boolean = false, length: Int = 1000) = window.shown(Page(start, minOf(start + 100, length)), start + 50, length, jumped)

    @Test fun smallStepsAddUpToPiecesWithoutGapsAndRepetitions() {
        // Every place is reported twice: resting without moving is nothing new.
        val pieces = listOfNotNull(at(0, jumped = true)) + (10..900 step 10).flatMap { listOfNotNull(at(it), at(it)) }
        assertEquals(Page(0, 100), pieces.first())
        assertEquals(1000, pieces.last().end)
        pieces.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
        assertEquals("$pieces", 19, pieces.size)
    }

    @Test fun aLittleBackAndForthIsStillTheSamePiece() {
        at(300, jumped = true)
        assertNull(at(330))
        assertNull(at(290))
        assertNull("Another font", at(310, jumped = true))
        assertEquals(Page(240, 300), at(240))
    }

    @Test fun aJumpAndAQuickScrollBeginAnew() {
        at(0, jumped = true)
        assertEquals(Page(500, 600), at(500))
        assertEquals(Page(200, 300), at(200, jumped = true))
    }

    @Test fun theLastLinesCountAtOnce() {
        at(880, jumped = true)
        assertEquals(Page(980, 1000), at(900))
        assertNull(at(900))
    }
}
