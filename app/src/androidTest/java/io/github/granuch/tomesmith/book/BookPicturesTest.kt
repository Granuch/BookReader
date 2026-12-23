package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.util.SizeF
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookPicturesTest {
    @Test fun thePicturesOfABookBecomePagesInTheirOrder() {
        val out = ContentBuilder(mergeBelow = 0)
        out.startSection()
        out.image("cover & more.jpg")
        out.startBlock(ContentBuilder.Block.PARAGRAPH)
        out.text("Words, and inside of them ")
        out.image("ornament.png")
        out.startSection()
        out.startBlock(ContentBuilder.Block.PARAGRAPH)
        out.text("More words with a false \"<img src=\"/image?id=none\">\".")
        out.image("drawing.SVG")
        out.image("ornament.png")
        out.image("folder/broken.png")
        out.image("gone.png")
        val files = mapOf("cover & more.jpg" to page(600, 900, Color.RED, Bitmap.CompressFormat.JPEG), "ornament.png" to page(80, 40, Color.BLUE), "folder/broken.png" to "no picture".toByteArray())
        val pictures = BookPictures(out.build(emptyMap(), "en"), files::get)
        assertEquals(listOf("cover & more.jpg", "ornament.png", "folder/broken.png", "gone.png"), pictures.names)
        assertEquals(listOf(SizeF(600f, 900f), SizeF(80f, 40f)), List(2, pictures::size))
        val target = Bitmap.createBitmap(60, 90, Bitmap.Config.ARGB_8888)
        pictures.draw(0, target, Matrix().apply { setScale(0.1f, 0.1f) })
        assertEquals(listOf(true, false), listOf(target.getPixel(20, 20), target.getPixel(50, 80)).map { Color.red(it) > 200 && Color.green(it) < 60 })
        for (page in 2..3) {
            assertThrows(IOException::class.java) { pictures.size(page) }
            assertThrows(IOException::class.java) { pictures.draw(page, target, Matrix()) }
        }
    }
}
