package io.github.granuch.tomesmith.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrightnessTest {
    private val saved = ArrayList<Float?>()

    private fun control(level: Float?) = BrightnessControl(level, { 0.5f }) { saved += it }

    @Test fun slidingStartsFromWhatTheScreenShows() {
        val control = control(null)
        control.slide(0.1f)
        assertTrue(control.isSliding)
        assertEquals(0.6f, control.level!!, 0.001f)
        // The distance is counted from the beginning, not from the last movement.
        control.slide(0.2f)
        assertEquals(0.7f, control.level!!, 0.001f)
        assertEquals(emptyList<Float?>(), saved)
        control.slide(null)
        assertFalse(control.isSliding)
        assertEquals(0.7f, saved.single()!!, 0.001f)
        control.slide(-0.1f)
        assertEquals(0.6f, control.level!!, 0.001f)
    }

    @Test fun theLevelStaysInItsRange() {
        val control = control(0.9f)
        control.slide(0.5f)
        assertEquals(1f, control.level!!, 0f)
        control.slide(-2f)
        assertEquals(0f, control.level!!, 0f)
        // Never quite black.
        assertTrue(lightOf(0f) > 0f)
    }

    @Test fun thePhoneCanTakeOverAgain() {
        val control = control(0.9f)
        control.followPhone(true)
        assertNull(control.level)
        control.followPhone(false)
        assertEquals(0.5f, control.level!!, 0f)
        assertEquals(listOf(null, 0.5f), saved)
    }

    @Test fun lightAndLevelBelongTogether() {
        for (i in 10..100) assertEquals(i / 100f, levelOf(lightOf(i / 100f)), 0.001f)
    }
}
