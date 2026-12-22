package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.SizeF
import java.io.File
import java.io.IOException

/** The pages of a PDF file, drawn by Android itself, which opens only one page at a time. */
class PdfBook(file: File) : FixedPages {
    private val renderer = open(file)
    private var closed = false

    override val pageCount: Int = renderer.pageCount
    override val isArt get() = false

    init {
        if (pageCount == 0) {
            close()
            throw BookException(BookError.EMPTY, "The file has no pages")
        }
    }

    /** In points, of which 72 are an inch. */
    override fun size(page: Int): SizeF = use(page) { SizeF(it.width.toFloat(), it.height.toFloat()) }

    override fun draw(page: Int, target: Bitmap, place: Matrix) = use(page) {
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
        BookMetadata(null, emptyList(), null, emptyList(), null, null, book.cover())
    }

    fun content(book: PdfBook): BookContent = book.content()
}
