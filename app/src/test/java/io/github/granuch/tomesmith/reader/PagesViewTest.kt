package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.book.Crop
import io.github.granuch.tomesmith.book.UsualMargins
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PagesViewTest {
    @Test fun aPageThatFitsHasNoRest() {
        for (step in listOf(1, -1)) {
            assertEquals(0f, restOfPage(step, 0f, 1000f, 1000))
            assertEquals("Smaller than the screen", 0f, restOfPage(step, 100f, 900f, 1000))
            assertEquals("Only paper", 0f, restOfPage(step, -15f, 1015f, 1000))
        }
    }

    @Test fun everythingIsReadOnTheWay() {
        for (length in listOf(1030f, 1500f, 1940f, 2000f, 3456f)) for (step in listOf(1, -1)) {
            // Forward from the top, back from the bottom.
            var top = if (step > 0) 0f else 1000 - length
            var taps = 0
            while (true) {
                val rest = restOfPage(step, top, top + length, 1000)
                if (rest == 0f) break
                assertTrue("Something of the last screen stays", rest <= 950f)
                top -= step * rest
                taps++
            }
            assertEquals("The whole page of $length was seen", if (step > 0) 1000 - length else 0f, top, 20f)
            assertTrue("In $taps taps", taps <= length / 900 + 1)
        }
    }

    @Test fun theArrangementIsRemembered() {
        val folder = createTempDirectory().toFile()
        val file = File(folder, "book")
        try {
            val margins = UsualMargins(400f, 600f, Crop(0.1f, 0f, 0.9f, 1f), Crop.WHOLE)
            val saved = SavedSizes(file)
            PagesMemory(saved).apply {
                assertNull(view)
                view = PagesView(12, 1.5f, 0.25f, 0f)
                this.margins = margins
            }
            saved.write()
            PagesMemory(SavedSizes(file)).let {
                assertEquals(PagesView(12, 1.5f, 0.25f, 0f), it.view)
                assertEquals(margins, it.margins)
            }
        } finally {
            folder.deleteRecursively()
        }
    }
}
