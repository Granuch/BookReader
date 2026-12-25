package io.github.granuch.tomesmith.reader

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageGlideTest {
    private val width = 1080f

    /** Where the page is at every picture of a screen that shows 120 of them in a second. */
    private fun PageGlide.pictures() = generateSequence(0f) { it + 1 / 120f }.takeWhile { it < seconds }.map(::at).toList() + at(seconds)

    @Test fun aTapBeginsAndEndsGently() {
        val glide = PageGlide(width, 0f, width)
        assertEquals(PageGlide.TURN_MS / 1000f, glide.seconds, 0.001f)
        val pictures = glide.pictures()
        assertEquals(width, pictures.first(), 0f)
        assertEquals(0f, pictures.last(), 0f)
        val steps = pictures.zipWithNext { a, b -> a - b }
        assertTrue("Always forward: $steps", steps.all { it >= 0 })
        assertTrue("No picture is far from the one before: $steps", steps.max() < width * 0.045f)
        assertTrue("The first and the last steps are small: $steps", steps.first() < width * 0.01f && steps.takeLast(5).all { it < width * 0.002f })
        assertTrue("No sudden change of the speed: $steps", steps.zipWithNext { a, b -> abs(a - b) }.max() < width * 0.012f)
    }

    @Test fun aPageThatIsLetGoKeepsTheSpeedOfTheFinger() {
        for (distance in listOf(-0.9f, -0.5f, 0.2f, 0.65f)) for (speed in listOf(0.6f, 2f, 5f)) {
            val towards = if (distance < 0) speed * width else -speed * width
            val glide = PageGlide(distance * width, towards, width)
            assertEquals("$distance, $speed", towards, glide.speedAt(0f), if (glide.seconds > 0 && abs(towards) * glide.seconds > 3 * abs(distance) * width) width * speed else 1f)
            assertEquals("The speed belongs to the way", towards.coerceIn(-3 * abs(distance) * width / glide.seconds, 3 * abs(distance) * width / glide.seconds), (glide.at(0.0005f) - glide.at(0f)) / 0.0005f, width * 0.05f)
        }
    }

    @Test fun nothingGoesPastItsPlace() {
        for (part in 1..20) for (speed in -30..30) {
            val distance = part / 20f * width
            val glide = PageGlide(distance, speed * width, width)
            val pictures = glide.pictures()
            assertTrue("$part, $speed: $pictures", pictures.all { it >= -0.01f })
            assertEquals(0f, pictures.last(), 0f)
            // Once it has turned around it comes back without stopping.
            val top = pictures.indexOf(pictures.max())
            assertTrue("$part, $speed: $pictures", pictures.drop(top).zipWithNext().all { (a, b) -> a >= b })
            assertTrue("$part, $speed takes ${glide.seconds}", glide.seconds in 0.03f..PageGlide.TURN_MS / 1000f + 0.001f)
            assertEquals("The other side is the same", -glide.at(0.02f), PageGlide(-distance, -speed * width, width).at(0.02f), 0.01f)
        }
    }

    /** The next turn may be wanted while the page of the last one is still on its way. */
    @Test fun aLongerWayTakesNoLonger() {
        val glide = PageGlide(1.7f * width, 0f, width)
        assertEquals(1.7f * width, glide.at(0f), 0f)
        assertEquals(PageGlide.TURN_MS / 1000f, glide.seconds, 0.001f)
    }

    @Test fun shorterWaysTakeLessTimeButDoNotSnap() {
        val times = listOf(0.1f, 0.3f, 0.6f, 1f).map { PageGlide(it * width, 0f, width).seconds }
        assertEquals(times.sorted(), times)
        assertTrue("$times", times[0] > 0.1f && times[2] > 0.25f)
        assertEquals("Nothing to do", 0f, PageGlide(0f, 500f, width).at(0f), 0f)
    }

    @Test fun theSpeedIsTheSlopeOfTheWay() {
        val glide = PageGlide(700f, -1500f, width)
        for (i in 1..9) {
            val time = glide.seconds * i / 10
            assertEquals((glide.at(time + 0.001f) - glide.at(time - 0.001f)) / 0.002f, glide.speedAt(time), 15f)
        }
    }

    @Test fun theCurveForScrollersIsTheSameWay() {
        val glide = PageGlide(1000f, 0f, 1000f)
        for (i in 0..10) assertEquals(1000 - glide.at(glide.seconds * i / 10), 1000 * PageGlide.ease(i / 10f), 0.5f)
    }
}
