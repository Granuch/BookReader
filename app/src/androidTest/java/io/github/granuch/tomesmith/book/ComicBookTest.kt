package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A picture in [color], with a black frame of a tenth of its width at the left and a green lower half on the right side. */
fun page(width: Int, height: Int, color: Int, format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG): ByteArray {
    val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    Canvas(picture).apply {
        drawColor(color)
        drawRect(0f, 0f, width * 0.1f, height.toFloat(), Paint().apply { this.color = Color.BLACK })
        drawRect(width / 2f, height / 2f, width.toFloat(), height.toFloat(), Paint().apply { this.color = Color.GREEN })
    }
    return ByteArrayOutputStream().also { picture.compress(format, 95, it) }.toByteArray()
}

fun comic(vararg files: Pair<String, ByteArray>, names: Charset = Charsets.UTF_8): ByteArray = ByteArrayOutputStream().also { out ->
    ZipOutputStream(out, names).use { zip ->
        for ((name, data) in files) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(data)
            zip.closeEntry()
        }
    }
}.toByteArray()

@RunWith(AndroidJUnit4::class)
class ComicBookTest {
    private val file = File.createTempFile("comic-test", null, InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    @After fun delete() {
        file.delete()
    }

    private fun assertColor(message: String, expected: Int, actual: Int) {
        for (channel in listOf(Color::red, Color::green, Color::blue)) assertEquals("$message: ${Integer.toHexString(actual)}", channel(expected).toDouble(), channel(actual).toDouble(), 12.0)
    }

    @Test fun picturesOfEveryKindAreDrawnInTheirOrder() {
        // A GIF of 10 x 20 pixels in one color.
        val gif = Base64.decode(GIF, Base64.DEFAULT)
        file.writeBytes(
            comic(
                "10.gif" to gif,
                "2.jpg" to page(300, 400, Color.BLUE, Bitmap.CompressFormat.JPEG),
                "9.webp" to page(400, 300, Color.YELLOW, Bitmap.CompressFormat.WEBP_LOSSLESS),
                "1.png" to page(600, 800, Color.RED),
                "ComicInfo.xml" to "<ComicInfo><Title>Road</Title><Manga>YesAndRightToLeft</Manga></ComicInfo>".toByteArray(),
            ),
        )
        assertEquals(BookFormat.CBZ, detectFormat(file))
        ComicBook(file).use { book ->
            assertEquals(4, ComicParser().content(book).length)
            assertEquals(ReadingDirection.RIGHT_TO_LEFT, book.info.direction)
            assertEquals(listOf(600f, 300f, 400f, 10f), List(4) { book.size(it).width })
            val colors = List(4) { i ->
                val picture = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                book.draw(i, picture, Matrix().apply { setScale(100 / book.size(i).width, 100 / book.size(i).height) })
                assertColor("Page $i", if (i == 3) Color.RED else Color.BLACK, picture.getPixel(4, 50))
                if (i < 3) assertColor("Page $i", Color.GREEN, picture.getPixel(75, 75))
                picture.getPixel(75, 25)
            }
            listOf(Color.RED, Color.BLUE, Color.YELLOW, Color.RED).zip(colors).forEachIndexed { i, (expected, actual) -> assertColor("Page $i", expected, actual) }
        }
    }

    @Test fun aPartOfAnEnlargedPageLiesWhereItBelongs() {
        file.writeBytes(comic("1.png" to page(1000, 2000, Color.RED)))
        ComicBook(file).use { book ->
            // Three times enlarged, and the middle of the page is the middle of the picture.
            val picture = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
            book.draw(0, picture, Matrix().apply { setScale(3f, 3f); postTranslate(150f - 1500f, 150f - 3000f) })
            assertColor("Above", Color.RED, picture.getPixel(200, 146))
            assertColor("Below", Color.GREEN, picture.getPixel(200, 154))
            assertColor("At the left", Color.RED, picture.getPixel(146, 200))
            assertColor("At the right", Color.GREEN, picture.getPixel(154, 200))
            // Beside the page there is only paper.
            book.draw(0, picture, Matrix().apply { setTranslate(-900f, 0f) })
            assertColor("Beside", Color.WHITE, picture.getPixel(200, 100))
            book.draw(0, picture, Matrix().apply { setTranslate(5000f, 0f) })
            assertColor("Far away", Color.WHITE, picture.getPixel(200, 100))
        }
    }

    @Test fun damagedAndEnormousPagesFailAlone() {
        val whole = page(600, 800, Color.RED)
        // A tiny file that claims to be a picture of 40000 x 40000 pixels.
        val bomb = ByteBuffer.wrap(whole.copyOf()).putInt(16, 40_000).putInt(20, 40_000).apply { putInt(29, CRC32().apply { update(array(), 12, 17) }.value.toInt()) }.array()
        assertEquals("Android itself believes it", 40_000, BitmapFactory.Options().apply { inJustDecodeBounds = true; BitmapFactory.decodeByteArray(bomb, 0, bomb.size, this) }.outWidth)
        file.writeBytes(comic("1.png" to "no picture".toByteArray(), "2.png" to bomb, "3.png" to ByteArray(0), "4.png" to whole.copyOf(60), "5.png" to whole))
        ComicBook(file).use { book ->
            assertEquals(5, book.pageCount)
            val picture = Bitmap.createBitmap(60, 80, Bitmap.Config.ARGB_8888)
            for (i in 0..2) assertThrows("Page $i", IOException::class.java) { book.size(i) }
            assertThrows(IOException::class.java) { book.draw(3, picture, Matrix().apply { setScale(0.1f, 0.1f) }) }
            book.draw(4, picture, Matrix().apply { setScale(0.1f, 0.1f) })
            assertColor("The last page", Color.GREEN, picture.getPixel(45, 60))
        }
        assertNull("Without the first page there is no cover, but the comic opens", ComicParser().metadata(file).cover)
    }

    @Test fun aVeryLargePageIsReadCoarsely() {
        file.writeBytes(comic("1.jpg" to page(6000, 9000, Color.BLUE, Bitmap.CompressFormat.JPEG)))
        ComicBook(file).use { book ->
            val picture = Bitmap.createBitmap(1080, 1620, Bitmap.Config.ARGB_8888)
            book.draw(0, picture, Matrix().apply { setScale(0.18f, 0.18f) })
            assertColor("Above", Color.BLUE, picture.getPixel(800, 700))
            assertColor("Below", Color.GREEN, picture.getPixel(800, 900))
        }
        assertEquals(listOf(1, 1, 2, 2, 4, 32), listOf(0.2f, 1.9f, 2f, 3.9f, 5.5f, 33f).map(ComicBook::coarseness))
    }

    @Test fun namesOfAnOldArchiveOnlyCostTheTitlesOfTheChapters() {
        val pages = arrayOf("Глава 10/1.png" to page(20, 20, Color.BLUE), "Глава 2/1.png" to page(20, 20, Color.RED))
        file.writeBytes(comic(*pages, names = Charset.forName("IBM866")))
        ComicBook(file).use { book ->
            assertEquals(2 to emptyList<Chapter>(), book.pageCount to book.chapters)
            val picture = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
            book.draw(0, picture, Matrix())
            assertColor("Chapter 2 comes first", Color.RED, picture.getPixel(15, 5))
        }
        file.writeBytes(comic(*pages))
        ComicBook(file).use { assertEquals(listOf("Глава 2", "Глава 10"), it.chapters.map(Chapter::title)) }
    }

    @Test fun theFirstPageIsTheCover() {
        file.writeBytes(comic("b.png" to page(600, 900, Color.RED), "a.png" to page(300, 450, Color.BLUE)))
        val cover = ComicParser().metadata(file).cover!!.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        assertEquals(480 to 720, cover.width to cover.height)
        assertColor("The colors of the first page", Color.BLUE, cover.getPixel(300, 100))
    }

    @Test fun otherFilesAreNoComics() {
        fun error(data: ByteArray): BookError {
            file.writeBytes(data)
            return assertThrows(BookException::class.java) { ComicBook(file) }.error
        }
        assertEquals(BookError.EMPTY, error(comic("read me.txt" to "Hello".toByteArray())))
        assertEquals(BookError.DAMAGED, error("Rar!\u001A and more".toByteArray()))
        assertEquals(BookError.DAMAGED, error(comic("1.png" to page(10, 10, Color.RED)).copyOf(40)))
    }

    @Test fun aClosedBookIsAFailureAndNoCrash() {
        file.writeBytes(comic("1.png" to page(10, 10, Color.RED)))
        val book = ComicBook(file)
        assertTrue(book.isArt)
        book.close()
        book.close()
        assertThrows(IOException::class.java) { book.size(0) }
        assertThrows(IOException::class.java) { book.draw(0, Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888), Matrix()) }
    }

    private companion object {
        const val GIF = "R0lGODdhCgAUAIEAAP8AAAAAAAAAAAAAACwAAAAACgAUAAAIGQABCBxIsKDBgwgTKlzIsKHDhxAjSpyoMCAAOw=="
    }
}
