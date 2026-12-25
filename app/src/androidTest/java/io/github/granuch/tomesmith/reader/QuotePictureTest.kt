package io.github.granuch.tomesmith.reader

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.settings.PageTheme
import io.github.granuch.tomesmith.ui.pageColors
import io.github.granuch.tomesmith.ui.quoteLine
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuotePictureTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val cover = File(context.cacheDir, "quote-cover-${System.nanoTime()}.png")

    @After fun clean() {
        cover.delete()
    }

    private fun draw(words: String, theme: PageTheme, color: QuoteColor = QuoteColor.GREEN) =
        quotePicture(context, words, QuotedBook(3, "Письма с перевала", "Анна Пример", cover), color, pageColors(theme, appIsDark = false))

    /** The middle of the cover, wherever the end of the picture is. */
    private fun Bitmap.cover() = getPixel(166, height - 201)

    @Test fun itHasTheColorsOfThePageAndGrowsWithTheWords() {
        cover.outputStream().use { Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
        for (theme in listOf(PageTheme.LIGHT, PageTheme.PAPER, PageTheme.GREY, PageTheme.BLACK)) {
            val colors = pageColors(theme, appIsDark = false)
            val short = draw("Моста больше нет.", theme)
            assertEquals("A square", 1080 to 1080, short.width to short.height)
            assertEquals(colors.background.toArgb(), short.getPixel(5, 5))
            assertEquals("The cover is cropped, not squeezed or left out", Color.MAGENTA, short.cover())
            // The line stands in the middle of the room above the cover.
            assertEquals(colors.quoteLine(QuoteColor.GREEN).toArgb(), short.getPixel(99, (96 + 1080 - 96 - 210 - 64) / 2))
        }
        val long = draw("Она писала ему каждую осень. ".repeat(34).trim(), PageTheme.LIGHT)
        assertTrue("${long.height}", long.width == 1080 && long.height in 1_500..2_600)
        assertEquals(Color.MAGENTA, long.cover())
        assertEquals("Nothing reaches the margin", setOf(Color.WHITE), (0 until long.height).mapTo(HashSet()) { long.getPixel(1080 - 60, it) })
    }

    @Test fun aBookWithoutAReadableCoverGetsADrawnOne() {
        val missing = draw("Моста больше нет.", PageTheme.LIGHT)
        cover.writeText("no picture")
        val broken = draw("Моста больше нет.", PageTheme.LIGHT)
        for (picture in listOf(missing, broken)) assertNotEquals(Color.WHITE, picture.getPixel(100, picture.height - 100))
    }
}
