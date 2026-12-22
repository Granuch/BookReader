package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** A page of every size in [sizes], white with a red square of 100 points in the corner. */
fun pdf(vararg sizes: Pair<Int, Int>): ByteArray = PdfDocument().run {
    sizes.forEachIndexed { i, (width, height) ->
        val page = startPage(PdfDocument.PageInfo.Builder(width, height, i + 1).create())
        page.canvas.drawRect(0f, 0f, 100f, 100f, Paint().apply { color = Color.RED })
        finishPage(page)
    }
    ByteArrayOutputStream().also { writeTo(it); close() }.toByteArray()
}

@RunWith(AndroidJUnit4::class)
class PdfBookTest {
    private val file = File.createTempFile("pdf-test", null, InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    @After fun delete() {
        file.delete()
    }

    @Test fun aPageCountsAsOneCharacter() {
        file.writeBytes(pdf(300 to 400, 400 to 300, 300 to 400))
        assertEquals(BookFormat.PDF, detectFormat(file))
        PdfBook(file).use { book ->
            assertEquals(3, book.pageCount)
            assertEquals(400f, book.size(1).width)
            val content = PdfParser().content(book)
            assertEquals(3, content.length)
            assertEquals(listOf(0, 1, 2), content.parts.map { it.start })
        }
    }

    @Test fun theFirstPageIsTheCover() {
        file.writeBytes(pdf(300 to 400, 400 to 300))
        val cover = PdfParser().metadata(file).cover!!.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        assertEquals(4.0 / 3, cover.height.toDouble() / cover.width, 0.01)
        assertEquals(true, Color.red(cover.getPixel(20, 20)) > 200 && Color.green(cover.getPixel(20, 20)) < 60)
        assertEquals(true, Color.green(cover.getPixel(cover.width - 20, cover.height - 20)) > 240)
    }

    @Test fun aFileThatIsNoPdfIsDamaged() {
        file.writeText("%PDF-1.4 and nothing else")
        assertEquals(BookError.DAMAGED, assertThrows(BookException::class.java) { PdfBook(file) }.error)
    }

    @Test fun aClosedBookIsAFailureAndNoCrash() {
        file.writeBytes(pdf(300 to 400))
        val book = PdfBook(file)
        book.close()
        book.close()
        assertThrows(IOException::class.java) { book.draw(0, Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888), Matrix()) }
    }
}
