package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.reader.PageText
import io.github.granuch.tomesmith.reader.TextRange
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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

/** Pages of 300 x 400 points with [lines] of text; the first one stands on the height 50 and every other 20 lower. */
fun textPdf(vararg pages: List<String>): ByteArray = PdfDocument().run {
    pages.forEachIndexed { i, lines ->
        val page = startPage(PdfDocument.PageInfo.Builder(300, 400, i + 1).create())
        lines.forEachIndexed { k, line -> page.canvas.drawText(line, 20f, 50f + 20 * k, Paint().apply { textSize = 14f }) }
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

    @Test fun everyLetterHasItsPlace() {
        file.writeBytes(textPdf(listOf("Hello, дорога.", "A find con-", "nected")))
        PdfBook(file).use { book ->
            assertTrue(book.hasLetters)
            val letters = book.letters(0)
            assertEquals("Hello, дорога.", letters.take(14).joinToString("") { it?.text ?: " " })
            assertNull("A space has no ink", letters[6])
            val line = letters.take(14).filterNotNull()
            assertTrue("From left to right", line.zipWithNext().all { (a, b) -> a.left < b.left && a.right <= b.right })
            assertTrue("Around the line at the height of 50 points: ${line.map { it.top to it.bottom }}", line.all { it.top > 35 && it.bottom < 56 && it.bottom > it.top })
            assertEquals(20f, line.first().left, 2f)
            val text = PageText(letters)
            assertEquals("Hello, дорога. A find connected", text.words(TextRange(0, letters.size)))
            // The hyphen is one letter although Android writes three signs for it, so the places behind it are right too.
            val last = letters.last()!!
            assertEquals("d", last.text)
            assertTrue("In the third line", last.top > 75 && last.bottom < 96)
            assertEquals(3, text.letters.areas(TextRange(0, letters.size)).size)
        }
    }

    @Test fun aPageWithoutTextHasNoLetters() {
        file.writeBytes(pdf(300 to 400))
        PdfBook(file).use { assertEquals(emptyList<PageLetter?>(), it.letters(0)) }
        PdfBook(file).let { book ->
            book.close()
            assertThrows(IOException::class.java) { book.letters(0) }
        }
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
