package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.stats.Speed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoReadingTest {
    @Test fun aPageStaysAsLongAsTheReaderUsuallyNeeds() {
        val own = Speed(1_000.0)
        assertEquals(60_000, timeOn(Page(500, 1_500), autoSpeed(own, 100, pages = false)))
        assertEquals("Faster", 40_000, timeOn(Page(500, 1_500), autoSpeed(own, 150, pages = false)))
        assertEquals("Slower", 120_000, timeOn(Page(500, 1_500), autoSpeed(own, 50, pages = false)))
        assertEquals("A page of a PDF counts as one", 90_000, timeOn(Page(4, 5), autoSpeed(Speed(1 / 1.5), 100, pages = true)))
    }

    @Test fun nothingFliesPastAndNothingStaysForever() {
        assertEquals("A picture", 4_000, timeOn(Page(500, 501), autoSpeed(Speed(1_000.0), 100, pages = false)))
        assertEquals(600_000, timeOn(Page(4, 5), autoSpeed(Speed(0.01), 100, pages = true)))
    }

    @Test fun withoutAnySpeedAUsualOneIsTaken() {
        assertTrue(timeOn(Page(0, 900), autoSpeed(null, 100, pages = false)) in 30_000..90_000)
        assertTrue(timeOn(Page(0, 1), autoSpeed(null, 100, pages = true)) in 60_000..180_000)
    }
}
