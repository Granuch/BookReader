package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import android.util.SizeF
import java.io.File
import java.io.IOException
import java.util.zip.ZipException

/**
 * The pictures of a CBZ file, which is a ZIP archive with one picture for every page.
 *
 * A picture is often much larger than the screen, so only the visible part is decoded, and only as finely
 * as it is needed.
 */
class ComicBook(file: File) : FixedPages {
    private var wrongNames = false
    private val zip = try {
        openZip(file) { wrongNames = true }
    } catch (e: ZipException) {
        throw BookException(BookError.DAMAGED, "Not a readable archive", e)
    }
    private val pages: List<String>
    private val sizes = HashMap<Int, SizeF>()
    private var closed = false

    internal val info: ComicInfo
    val chapters: List<Chapter>

    init {
        try {
            if (zip.size() > MAX_FILES) throw BookException(BookError.TOO_LARGE, "The archive has too many files")
            val files = zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.toList()
            pages = comicPages(files)
            if (pages.isEmpty()) throw BookException(BookError.EMPTY, "The archive has no pictures")
            info = files.filter { it.substringAfterLast('/').equals(ComicInfo.NAME, ignoreCase = true) }.minByOrNull { path -> path.count { it == '/' } }?.let(::readInfo) ?: ComicInfo.NONE
            // As titles the wrong names would be nonsense.
            chapters = if (wrongNames) emptyList() else comicChapters(pages)
        } catch (e: BookException) {
            zip.close()
            throw e
        }
    }

    override val pageCount: Int get() = pages.size
    override val isArt get() = true

    /** In pixels of the picture. */
    override fun size(page: Int): SizeF = use(page) { path ->
        sizes.getOrPut(page) {
            LimitedInputStream(zip.getInputStream(zip.getEntry(path)), MAX_PICTURE_BYTES).use(::pictureSize)
        }
    }

    override fun draw(page: Int, target: Bitmap, place: Matrix) {
        val size = size(page)
        use(page) { path ->
            drawPicture(size, target, place) { LimitedInputStream(zip.getInputStream(zip.getEntry(path)), MAX_PICTURE_BYTES).use { it.readBytes() } }
        }
    }

    @Synchronized private fun <T> use(page: Int, block: (path: String) -> T): T {
        if (closed) throw IOException("The book is closed")
        return try {
            block(pages[page])
        } catch (e: BookException) {
            throw IOException("Page $page is too large", e)
        } catch (e: RuntimeException) {
            throw IOException("Page $page is damaged", e)
        }
    }

    /** What is said about a comic is not worth losing its pages for. */
    private fun readInfo(path: String): ComicInfo = try {
        LimitedInputStream(zip.getInputStream(zip.getEntry(path)), MAX_INFO_BYTES).use(ComicInfo::parse)
    } catch (e: BookException) {
        Log.w(TAG, "The description of a comic is too large", e)
        ComicInfo.NONE
    } catch (e: IOException) {
        Log.w(TAG, "The description of a comic is damaged", e)
        ComicInfo.NONE
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        zip.close()
    }

    companion object {
        private const val TAG = "ComicBook"
        private const val MAX_FILES = 20_000
        private const val MAX_INFO_BYTES = 1024 * 1024L
    }
}

class ComicParser {
    /** The first page is the cover. */
    fun metadata(file: File): BookMetadata = ComicBook(file).use { it.info.metadata.withCover(it.cover()) }

    fun content(book: ComicBook): BookContent = book.content(book.chapters, book.info.metadata.language)
}
