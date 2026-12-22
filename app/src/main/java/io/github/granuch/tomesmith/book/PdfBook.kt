package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.SizeF
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/**
 * The pages of a PDF file, drawn by Android itself. In such a book one page counts as one character,
 * so places, percentages and statistics work as in every other book.
 *
 * Android opens only one page at a time, so the calls wait for each other. None belongs to the main thread.
 */
class PdfBook(file: File) : Closeable {
    private val renderer = open(file)
    private var closed = false

    val pageCount: Int = renderer.pageCount

    init {
        if (pageCount == 0) {
            close()
            throw BookException(BookError.EMPTY, "The file has no pages")
        }
    }

    /** In points, of which 72 are an inch. Throws [IOException] for a damaged page. */
    fun size(page: Int): SizeF = use(page) { SizeF(it.width.toFloat(), it.height.toFloat()) }

    /** Draws a page on white paper. [place] leads from points to the pixels of [target]. */
    fun draw(page: Int, target: Bitmap, place: Matrix) = use(page) {
        target.eraseColor(Color.WHITE)
        it.render(target, null, place, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
    }

    @Synchronized private fun <T> use(page: Int, block: (PdfRenderer.Page) -> T): T {
        if (closed) throw IOException("The book is closed")
        return try {
            renderer.openPage(page).use(block)
        } catch (e: RuntimeException) {
            throw IOException("Page $page is damaged", e)
        }
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        renderer.close()
    }

    private companion object {
        fun open(file: File): PdfRenderer {
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                return PdfRenderer(descriptor)
            } catch (e: SecurityException) {
                descriptor.close()
                throw BookException(BookError.PROTECTED, "The file needs a password", e)
            } catch (e: IOException) {
                descriptor.close()
                throw BookException(BookError.DAMAGED, "Not a readable PDF file", e)
            }
        }
    }
}

class PdfParser {
    /** The first page is the cover. */
    fun metadata(file: File): BookMetadata = PdfBook(file).use { book ->
        BookMetadata(null, emptyList(), null, emptyList(), null, null, cover(book))
    }

    fun content(book: PdfBook): BookContent = BookContent(List(book.pageCount) { BookPart("", it, 1) }, emptyList(), emptyMap(), emptyMap(), null)

    private fun cover(book: PdfBook): ByteArray? {
        val size = try {
            book.size(0)
        } catch (e: IOException) {
            // The other pages may still be fine.
            return null
        }
        val scale = COVER_WIDTH / size.width
        val height = (size.height * scale).roundToInt().coerceIn(1, 3 * COVER_WIDTH)
        val picture = Bitmap.createBitmap(COVER_WIDTH, height, Bitmap.Config.ARGB_8888)
        book.draw(0, picture, Matrix().apply { setScale(scale, scale) })
        return ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }

    private companion object {
        const val COVER_WIDTH = 480
    }
}
