package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.ext.SdkExtensions
import android.util.Base64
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
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Whether this Android can tell the letters of a PDF, find its links to the web and take a password. Older ones learn it
 * from Google Play, which an emulator does not have. Decided here and not by the app, or a mistake there would skip the tests.
 */
internal val newPdf = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM || SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13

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

/** The objects of a PDF file one after the other. The first one is the catalog. */
fun rawPdf(vararg objects: String): ByteArray {
    val file = StringBuilder("%PDF-1.7\n")
    val places = objects.mapIndexed { i, content -> file.length.also { file.append("${i + 1} 0 obj\n$content\nendobj\n") } }
    val table = file.length
    file.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
    places.forEach { file.append("%010d 00000 n \n".format(it)) }
    return file.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$table\n%%EOF\n").toString().toByteArray(Charsets.ISO_8859_1)
}

/** Two pages of 300 x 400 points. The first one has a link to the second page 40 points below its top, one to the web at 80 and one to a file at 120, all 20 high. */
fun linkedPdf(): ByteArray = rawPdf(
    "<< /Type /Catalog /Pages 2 0 R >>",
    "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >>",
    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Annots [5 0 R 6 0 R 7 0 R] >>",
    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] >>",
    "<< /Type /Annot /Subtype /Link /Rect [30 340 270 360] /Border [0 0 0] /Dest [4 0 R /XYZ 0 400 0] >>",
    "<< /Type /Annot /Subtype /Link /Rect [30 300 270 320] /Border [0 0 0] /A << /S /URI /URI (https://example.org/book) >> >>",
    "<< /Type /Annot /Subtype /Link /Rect [30 260 270 280] /Border [0 0 0] /A << /S /URI /URI (file:///sdcard/a.txt) >> >>",
)

const val PASSWORD = "open sesame"

/** One empty page, which opens with [PASSWORD]. */
val lockedPdf: ByteArray get() = Base64.decode(
    "JVBERi0xLjMKJeLjz9MKMSAwIG9iago8PAovUHJvZHVjZXIgPGE5N2RkOTcxMWFhNTYxOTAyMGNkNzUxZDYzODhmM2JiMmQ3NjNjOTI2ODVkNmNmY2FkZjAyYjgwOTdhN2U5ZGE+Cj4+CmVuZG9iag" +
    "oyIDAgb2JqCjw8Ci9UeXBlIC9QYWdlcwovQ291bnQgMQovS2lkcyBbIDQgMCBSIF0KPj4KZW5kb2JqCjMgMCBvYmoKPDwKL1R5cGUgL0NhdGFsb2cKL1BhZ2VzIDIgMCBSCj4+CmVuZG9iago0IDAg" +
    "b2JqCjw8Ci9UeXBlIC9QYWdlCi9SZXNvdXJjZXMgPDwKPj4KL01lZGlhQm94IFsgMC4wIDAuMCAzMDAgNDAwIF0KL1BhcmVudCAyIDAgUgo+PgplbmRvYmoKNSAwIG9iago8PAovViA0Ci9SIDQKL0" +
    "xlbmd0aCAxMjgKL1AgNDI5NDk2NzI5MgovRmlsdGVyIC9TdGFuZGFyZAovTyA8MTFhMDgzNDM4MDM1MjhhNWM4NTZiYjMxOWE2YmRlMGNhMTkwOWU0OGU4ZDA4NTNlNmM4OTQzMTY5MDc5Nzk1Zj4K" +
    "L1UgPDU2YmZjM2RiZDA3NGY2OWM3YTg2NzdlODNlYjc5NzcxMjhiZjRlNWU0ZTc1OGE0MTY0MDA0ZTU2ZmZmYTAxMDg+Ci9DRiA8PAovU3RkQ0YgPDwKL0F1dGhFdmVudCAvRG9jT3BlbgovQ0ZNIC" +
    "9BRVNWMgovTGVuZ3RoIDE2Cj4+Cj4+Ci9TdG1GIC9TdGRDRgovU3RyRiAvU3RkQ0YKPj4KZW5kb2JqCnhyZWYKMCA2CjAwMDAwMDAwMDAgNjU1MzUgZiAKMDAwMDAwMDAxNSAwMDAwMCBuIAowMDAw" +
    "MDAwMTEzIDAwMDAwIG4gCjAwMDAwMDAxNzIgMDAwMDAgbiAKMDAwMDAwMDIyMSAwMDAwMCBuIAowMDAwMDAwMzE1IDAwMDAwIG4gCnRyYWlsZXIKPDwKL1NpemUgNgovUm9vdCAzIDAgUgovSW5mby" +
    "AxIDAgUgovSUQgWyA8NjdhMzcxYWNlMmI5MTUxODRjYWY1ZTkxYzU0ZTk0YTY+IDw2N2EzNzFhY2UyYjkxNTE4NGNhZjVlOTFjNTRlOTRhNj4gXQovRW5jcnlwdCA1IDAgUgo+PgpzdGFydHhyZWYK" +
    "NjIyCiUlRU9GCg==",
    Base64.DEFAULT,
)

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
        assumeTrue("This Android cannot tell the letters", newPdf)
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
            assertEquals("The quick way to the words says the same", "Hello, дорога. A find connected", pageWords(book.text(0)))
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

    @Test fun aLinkLeadsToAPageOrToTheWeb() {
        file.writeBytes(linkedPdf())
        PdfBook(file).use { book ->
            val links = book.links(0)
            // An older Android tells nothing about the web.
            assertEquals("The one to a file is left out", listOf(1 to null) + if (newPdf) listOf(null to "https://example.org/book") else emptyList(), links.map { it.page to it.address })
            assertEquals(1, links.linkAt(100f, 50f, 0f)?.page)
            if (newPdf) assertEquals("https://example.org/book", links.linkAt(100f, 90f, 0f)?.address)
            assertNull(links.linkAt(100f, 130f, 0f))
            assertEquals(emptyList<PageLink>(), book.links(1))
        }
    }

    @Test fun theContentsLeadToThePages() {
        file.writeBytes(rawPdf(
            "<< /Type /Catalog /Pages 2 0 R /Outlines 5 0 R >>",
            "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] >>",
            "<< /First 6 0 R /Last 7 0 R /Count 2 >>",
            "<< /Title (Beginning) /Parent 5 0 R /Next 7 0 R /Dest [3 0 R /Fit] >>",
            "<< /Title (End) /Parent 5 0 R /Prev 6 0 R /A << /S /GoTo /D [4 0 R /Fit] >> >>",
        ))
        PdfBook(file).use { assertEquals(listOf(Chapter("Beginning", 0, 0), Chapter("End", 1, 0)), PdfParser().content(it).chapters) }
        file.writeBytes(pdf(300 to 400))
        PdfBook(file).use { assertEquals("Without contents it is a book too", emptyList<Chapter>(), PdfParser().content(it).chapters) }
    }

    @Test fun aPasswordOpensTheFile() {
        file.writeBytes(lockedPdf)
        for (wrong in listOf(null, "Open sesame")) assertEquals(BookError.LOCKED, assertThrows(BookException::class.java) { PdfBook(file, wrong) }.error)
        if (newPdf) {
            PdfBook(file, PASSWORD).use { assertEquals(1, it.pageCount) }
        } else {
            assertEquals("Nobody can open it on this Android", BookError.LOCKED, assertThrows(BookException::class.java) { PdfBook(file, PASSWORD) }.error)
        }
        assertNull("Nobody has seen its pages yet", PdfParser().metadata(file).cover)
    }

    @Test fun aClosedBookIsAFailureAndNoCrash() {
        file.writeBytes(pdf(300 to 400))
        val book = PdfBook(file)
        book.close()
        book.close()
        assertThrows(IOException::class.java) { book.draw(0, Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888), Matrix()) }
    }
}
