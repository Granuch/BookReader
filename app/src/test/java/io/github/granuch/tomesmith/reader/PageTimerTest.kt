package io.github.granuch.tomesmith.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageTimerTest {
    private var time = 1_000_000L
    private val timer = PageTimer(elapsed = { time }, now = { time + 5_000_000 })

    private fun wait(seconds: Int) {
        time += seconds * 1000L
    }

    private val first = Page(0, 100)
    private val second = Page(100, 200)

    @Test fun measuresEveryPage() {
        timer.resume()
        assertNull(timer.show(1, first))
        val opened = time
        wait(40)
        val visit = timer.show(1, second)!!
        assertEquals(40_000, visit.shownMs)
        assertEquals(40_000, visit.countedMs)
        assertEquals(first, visit.page)
        assertEquals(opened + 5_000_000, visit.openedAt)
        wait(10)
        val last = timer.close()!!
        assertEquals(10_000, last.shownMs)
        assertEquals(visit.session, last.session)
        assertNotEquals(visit.number, last.number)
    }

    @Test fun askingDoesNotStopTheClock() {
        assertNull(timer.soFar())
        timer.resume()
        timer.show(1, first)
        wait(10)
        val now = timer.soFar()!!
        assertEquals(10_000, now.shownMs)
        wait(5)
        val later = timer.pause()!!
        assertEquals("The same visit, only longer", now.copy(shownMs = 15_000), later)
        assertNull("Nobody sees the page", timer.soFar())
    }

    @Test fun idleTimeAndQuickLooksAreNotCounted() {
        timer.resume()
        timer.show(1, first)
        wait(600)
        val idle = timer.show(1, second)!!
        assertEquals(600_000, idle.shownMs)
        assertEquals(120_000, idle.countedMs)
        wait(2)
        assertEquals(0, timer.close()!!.countedMs)
    }

    @Test fun theLimitFollowsTheUsualTimeOfAPage() {
        assertEquals(listOf(120_000L, 30_000L, 150_000L, 300_000L), listOf(null, 5_000L, 50_000L, 200_000L).map(Visit::limitFor))
        timer.resume()
        timer.show(1, first, limitMs = 60_000)
        wait(50)
        // The screen was off for a long time: it is a new session, but still the same page.
        timer.pause()
        wait(3600)
        timer.resume()
        wait(500)
        assertEquals(60_000, timer.show(1, second)!!.countedMs)
    }

    @Test fun timeWithTheScreenOffIsNotMeasured() {
        timer.resume()
        timer.show(1, first)
        wait(20)
        val saved = timer.pause()!!
        assertEquals(20_000, saved.shownMs)
        wait(60)
        assertNull(timer.pause())
        timer.resume()
        wait(10)
        val visit = timer.show(1, second)!!
        // The same visit goes on, so the page is not counted twice.
        assertEquals(saved.number, visit.number)
        assertEquals(30_000, visit.shownMs)
    }

    @Test fun afterALongBreakThereIsANewSession() {
        timer.resume()
        timer.show(1, first)
        wait(20)
        val before = timer.pause()!!
        wait(3_600)
        timer.resume()
        wait(10)
        val after = timer.close()!!
        assertNotEquals(before.session, after.session)
        assertNotEquals(before.number, after.number)
        assertEquals(10_000, after.shownMs)
        assertEquals(before.openedAt + 3_620_000, after.openedAt)
        assertEquals(after.openedAt, after.sessionStartedAt)
    }

    @Test fun nothingIsMeasuredBeforeTheReaderIsVisible() {
        timer.show(1, first)
        wait(50)
        timer.resume()
        wait(5)
        assertEquals(5_000, timer.pause()!!.shownMs)
    }

    @Test fun everyOpeningIsASessionAndTheSamePageIsNotRestarted() {
        timer.resume()
        timer.show(1, first)
        wait(5)
        assertNull(timer.show(1, first))
        wait(5)
        val one = timer.close()!!
        assertEquals(10_000, one.shownMs)
        assertNull(timer.close())
        timer.resume()
        timer.show(1, first)
        wait(5)
        assertNotEquals(one.session, timer.close()!!.session)
    }
}
