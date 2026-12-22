package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.models.selection.SelectionBoundary
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.SizeF
import androidx.annotation.RequiresApi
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

    override val hasLetters get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

    override fun letters(page: Int): List<PageLetter?> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) use(page, ::letters) else emptyList()

    /**
     * Android gives the text of a page without places, and the place of a piece of it only as a whole. So it is
     * asked for every single letter, which takes less than a tenth of a millisecond for each.
     */
    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun letters(page: PdfRenderer.Page): List<PageLetter?> {
        // Never less than the number of letters: a hyphen at the end of a line is one of them and takes three signs here.
        val count = page.textContents.sumOf { it.text.length }.coerceAtMost(MAX_LETTERS)
        return List(count) { i ->
            val found = page.selectContent(SelectionBoundary(i), SelectionBoundary(i + 1))?.selectedTextContents?.firstOrNull()
            val area = found?.bounds?.firstOrNull()
            val text = found?.text?.trimEnd('\r', '\n')
            if (area == null || text.isNullOrBlank()) null else PageLetter(text, area.left, area.top, area.right, area.bottom, endsLine = text.length < found.text.length)
        }.dropLastWhile { it == null }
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
        /** More than the densest page of a newspaper. */
        const val MAX_LETTERS = 40_000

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
