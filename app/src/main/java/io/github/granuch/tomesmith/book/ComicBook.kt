package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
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
            // Only the beginning of the file is read.
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            LimitedInputStream(zip.getInputStream(zip.getEntry(path)), MAX_PAGE_BYTES).use { BitmapFactory.decodeStream(it, null, options) }
            val (width, height) = options.outWidth to options.outHeight
            if (width <= 0 || height <= 0) throw IOException("Not a picture")
            if (width.toLong() * height > MAX_PIXELS) throw IOException("The picture is too large: $width x $height")
            SizeF(width.toFloat(), height.toFloat())
        }
    }

    override fun draw(page: Int, target: Bitmap, place: Matrix) {
        val size = size(page)
        use(page) { path ->
            target.eraseColor(Color.WHITE)
            val back = Matrix()
            if (!place.invert(back)) throw IOException("The page has no size")
            val seen = RectF(0f, 0f, target.width.toFloat(), target.height.toFloat()).also(back::mapRect)
            // Outside of the picture the paper stays white.
            if (!seen.intersect(0f, 0f, size.width, size.height)) return@use
            val part = Rect().also(seen::roundOut)
            val data = LimitedInputStream(zip.getInputStream(zip.getEntry(path)), MAX_PAGE_BYTES).use { it.readBytes() }
            val (picture, area) = decode(data, part, size, coarseness(back.mapRadius(1f)))
            Canvas(target).apply { concat(place) }.drawBitmap(picture, null, area, Paint(Paint.FILTER_BITMAP_FLAG))
            picture.recycle()
        }
    }

    /** Returns a picture and the part of the page that it shows. */
    private fun decode(data: ByteArray, part: Rect, size: SizeF, sample: Int): Pair<Bitmap, RectF> {
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoder = try {
            BitmapRegionDecoder.newInstance(data, 0, data.size)
        } catch (e: IOException) {
            // Android cannot read a part of every kind of picture, for example of a GIF.
            null
        }
        if (decoder != null) {
            try {
                decoder.decodeRegion(part, options)?.let { return it to RectF(part) }
            } catch (e: IllegalArgumentException) {
                throw IOException("The picture is damaged", e)
            } finally {
                decoder.recycle()
            }
        }
        // Such a picture is unpacked as a whole, whatever the size of the result is.
        if (size.width * size.height > MAX_WHOLE_PIXELS) throw IOException("The picture is too large for its kind")
        val whole = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: throw IOException("The picture is damaged")
        return whole to RectF(0f, 0f, size.width, size.height)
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
        private const val MAX_PAGE_BYTES = 50 * 1024 * 1024L

        /** A small file may claim any size. The largest scans have less than 100 million. */
        private const val MAX_PIXELS = 200_000_000L
        private const val MAX_WHOLE_PIXELS = 30_000_000f

        /**
         * How many pixels in a row may become one, when [pixels] of the picture lie in one of the screen. The
         * decoder knows only powers of two, and what is still too fine is made smaller while it is drawn.
         */
        internal fun coarseness(pixels: Float): Int {
            var sample = 1
            while (sample * 2 <= pixels) sample *= 2
            return sample
        }
    }
}

class ComicParser {
    /** The first page is the cover. */
    fun metadata(file: File): BookMetadata = ComicBook(file).use { it.info.metadata.withCover(it.cover()) }

    fun content(book: ComicBook): BookContent = book.content(book.chapters, book.info.metadata.language)
}
