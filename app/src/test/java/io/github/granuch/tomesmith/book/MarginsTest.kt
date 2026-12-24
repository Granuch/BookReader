package io.github.granuch.tomesmith.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarginsTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    /** A page of 100 x 200 on [paper]. */
    private class Sheet(paper: Int) {
        val pixels = IntArray(100 * 200) { paper }

        fun fill(left: Int, top: Int, right: Int, bottom: Int, color: Int) = apply { for (y in top until bottom) for (x in left until right) pixels[y * 100 + x] = color }

        val ink get() = inkOf(pixels, 100, 200)
    }

    @Test fun inkIsFoundOnPaperOfAnyShade() {
        val text = Crop(0.2f, 0.1f, 0.7f, 0.9f)
        assertEquals(text, Sheet(white).fill(20, 20, 70, 30, black).fill(30, 170, 60, 180, black).ink)
        assertEquals("Yellow paper of a scan", text, Sheet(0xFFE8DCB8.toInt()).fill(20, 20, 70, 180, 0xFF605040.toInt()).ink)
        assertEquals("A colored line is ink too", text, Sheet(white).fill(20, 20, 70, 180, 0xFFFF0000.toInt()).ink)
        assertNull("An empty page", Sheet(white).ink)
        assertNull("A shade that nobody sees", Sheet(white).fill(20, 20, 70, 180, 0xFFF0F0F0.toInt()).ink)
        assertEquals("A picture on dark paper", Crop.WHOLE, Sheet(0xFF202020.toInt()).fill(20, 20, 70, 180, white).ink)
        assertEquals("Up to the edge", Crop.WHOLE, Sheet(white).fill(0, 0, 100, 2, black).fill(0, 198, 100, 200, black).ink)
    }

    @Test fun paleLettersAreInkOnCleanPaper() {
        val note = Crop(0.05f, 0.1f, 0.7f, 0.9f)
        fun page(paper: Int) = Sheet(paper).fill(20, 20, 70, 180, black)
        assertEquals("A gray note beside the text", note, page(white).fill(5, 100, 15, 106, 0xFFE6E6E6.toInt()).ink)
        val scan = page(white)
        // Paper under a scanner has many shades.
        for (i in scan.pixels.indices) if (scan.pixels[i] == white) scan.pixels[i] = 0xFF000000.toInt() or (0x010101 * (235 + i * 7 % 20))
        assertEquals("The shades of real paper are none", Crop(0.2f, 0.1f, 0.7f, 0.9f), scan.ink)
    }

    @Test fun dustIsNoInk() {
        val page = Sheet(white).fill(20, 20, 70, 180, black)
        val clean = page.ink
        page.fill(3, 5, 4, 6, black).fill(95, 190, 96, 191, black).fill(5, 100, 7, 101, black)
        assertEquals(clean, page.ink)
        assertNull(Sheet(white).fill(50, 50, 51, 51, black).ink)
        // A thin line has two neighbors everywhere but at its ends.
        assertEquals(Crop(0.21f, 0.5f, 0.79f, 0.505f), Sheet(white).fill(20, 100, 80, 101, black).ink)
    }

    @Test fun mostPagesDecideAboutTheMargins() {
        val text = Crop(0.15f, 0.1f, 0.85f, 0.9f)
        val short = Crop(0.15f, 0.1f, 0.85f, 0.3f)
        val inks = listOf(text, text, short, text, Crop.WHOLE)
        val usual = usualCrop(inks)
        assertCrop(Crop(0.135f, 0.085f, 0.865f, 0.915f), usual)
        assertEquals("Only pictures", Crop.WHOLE, usualCrop(List(4) { Crop.WHOLE }))
        assertEquals("Nothing is known", Crop.WHOLE, usualCrop(emptyList()))
    }

    private fun assertCrop(expected: Crop, now: Crop) {
        for ((a, b) in listOf(expected.left to now.left, expected.top to now.top, expected.right to now.right, expected.bottom to now.bottom)) assertEquals("$expected and $now", a, b, 0.0002f)
    }

    private val margins = UsualMargins(400f, 600f, even = Crop(0.1f, 0.1f, 0.8f, 0.9f), odd = Crop(0.2f, 0.1f, 0.9f, 0.9f))

    @Test fun nothingPrintedIsEverCutOff() {
        val short = Crop(0.3f, 0.2f, 0.6f, 0.4f)
        assertEquals("The end of a chapter looks like the pages before it", margins.even, margins.crop(4, 400f, 600f, short))
        assertEquals("The other side of the sheet", margins.odd, margins.crop(5, 400.4f, 600f, short))
        assertEquals("An empty page", margins.odd, margins.crop(5, 400f, 600f, null))
        assertCrop(Crop(0.035f, 0.1f, 0.8f, 1f), margins.crop(4, 400f, 600f, Crop(0.05f, 0.2f, 0.5f, 0.99f)))
        assertEquals("A picture fills the page", Crop.WHOLE, margins.crop(4, 400f, 600f, Crop.WHOLE))
        // A page of another size has margins of its own, but one word on it does not fill the screen.
        assertCrop(Crop(0.185f, 0.285f, 0.7f, 0.7f), margins.crop(4, 600f, 400f, Crop(0.2f, 0.3f, 0.3f, 0.35f)))
        assertEquals(Crop.WHOLE, margins.crop(4, 600f, 400f, null))
    }

    @Test fun marginsAreRemembered() {
        assertEquals(margins, UsualMargins.of(margins.toList()))
        assertTrue("Every number is above zero, as in the file", UsualMargins(400f, 600f, Crop.WHOLE, Crop.WHOLE).toList().all { it > 0 })
        assertNull(UsualMargins.of(listOf(1, 2, 3)))
        assertNull("The right edge is left of the left one", UsualMargins.of(margins.toList().toMutableList().also { it[2] = 9_999 }))
    }

    @Test fun pagesFromAllOverTheBookAreLookedAt() {
        assertEquals(listOf(0, 1, 2), samplePages(3))
        for (count in 1..60) assertTrue("$count", samplePages(count).let { pages -> pages.all { it in 0 until count } && pages.distinct().size == pages.size })
        val pages = samplePages(400)
        assertEquals(listOf(200, 201), pages.take(2))
        assertEquals("As many left as right pages", 5, pages.count { it % 2 == 0 })
    }
}
