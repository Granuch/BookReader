package io.github.granuch.tomesmith.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookColorsTest {
    private val grey = 0xFF808080.toInt()

    @Test fun aSmallColorfulPartDecides() {
        val pixels = IntArray(1000) { if (it < 50) 0xFFC02010.toInt() else grey }
        assertEquals(Color(0xFFC02010), colorOf(pixels))
    }

    @Test fun aGreyPictureHasNoColor() {
        assertNull(colorOf(IntArray(1000) { grey }))
        assertNull(colorOf(IntArray(0)))
    }
}
