package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.os.ParcelFileDescriptor
import android.util.SizeF
import java.io.File
import java.io.IOException

/**
 * The pages of a PDF file, read by Android itself, which opens only one page at a time. Without the right [password]
 * a file that has one is [BookError.LOCKED]. The password is forgotten as soon as the file is open.
 */
class PdfBook(private val file: File, private var password: String? = null) : FixedPages {
    private val engine = open(file, password)
    private var closed = false

    /** Read when somebody asks for the first time: the library only wants the cover. */
    private val structure by lazy { pdfStructure(file, pageCount, password).also { password = null } }
    private var structured = false

    override val pageCount: Int = engine.pageCount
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
        it.draw(target, place)
    }

    override val hasLetters get() = engine.knowsWords

    override fun text(page: Int): String = use(page) { it.text() }

    override fun letters(page: Int): List<PageLetter?> = use(page) { it.letters() }

    override fun links(page: Int): List<PageLink> = use(page) { shown ->
        val told = shown.links().filter { it.page in 0 until pageCount || it.address != null }
        val inner = structure()?.links(page, shown.width.toFloat(), shown.height.toFloat())
        if (inner.isNullOrEmpty()) told else inner + told.filter { it.address != null }
    }

    /** The table of contents, which Android does not tell. */
    @Synchronized fun chapters(): List<Chapter> = if (closed) emptyList() else structure()?.chapters.orEmpty()

    private fun structure(): PdfStructure? {
        structured = true
        return structure
    }

    @Synchronized private fun <T> use(page: Int, block: (PdfPage) -> T): T {
        if (closed) throw IOException("The book is closed")
        return try {
            engine.page(page).use(block)
        } catch (e: RuntimeException) {
            throw IOException("Page $page is damaged", e)
        }
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        password = null
        if (structured) structure?.close()
        engine.close()
    }

    companion object {
        /** Whether this version of Android can open a file with a password. */
        val takesPasswords get() = PdfEngine.takesPasswords

        private fun open(file: File, password: String?): PdfEngine {
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                return PdfEngine.open(descriptor, password)
            } catch (e: SecurityException) {
                descriptor.close()
                throw BookException(BookError.LOCKED, "The file needs a password", e)
            } catch (e: IOException) {
                descriptor.close()
                throw BookException(BookError.DAMAGED, "Not a readable PDF file", e)
            }
        }
    }
}

class PdfParser {
    /** The first page is the cover. A file with a password belongs to the library too, but nobody has seen its pages yet. */
    fun metadata(file: File): BookMetadata {
        val cover = try {
            PdfBook(file).use { it.cover() }
        } catch (e: BookException) {
            if (e.error != BookError.LOCKED) throw e
            null
        }
        return BookMetadata(null, emptyList(), null, emptyList(), null, null, cover)
    }

    fun content(book: PdfBook): BookContent = book.content(book.chapters())
}
