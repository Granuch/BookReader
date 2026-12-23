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
import android.util.SizeF
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder

internal const val MAX_PICTURE_BYTES = 50 * 1024 * 1024L

/** A small file may claim any size. The largest scans have less than 100 million. */
private const val MAX_PIXELS = 200_000_000L
private const val MAX_WHOLE_PIXELS = 30_000_000f

/** The size in pixels. Only the beginning of [input] is read. */
internal fun pictureSize(input: InputStream): SizeF {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeStream(input, null, options)
    val (width, height) = options.outWidth to options.outHeight
    if (width <= 0 || height <= 0) throw IOException("Not a picture")
    if (width.toLong() * height > MAX_PIXELS) throw IOException("The picture is too large: $width x $height")
    return SizeF(width.toFloat(), height.toFloat())
}

/** Draws the part of a picture that [target] shows, on white paper. [place] leads from pixels of the picture to those of [target]. */
internal fun drawPicture(size: SizeF, target: Bitmap, place: Matrix, data: () -> ByteArray) {
    target.eraseColor(Color.WHITE)
    val back = Matrix()
    if (!place.invert(back)) throw IOException("The page has no size")
    val seen = RectF(0f, 0f, target.width.toFloat(), target.height.toFloat()).also(back::mapRect)
    // Outside of the picture the paper stays white.
    if (!seen.intersect(0f, 0f, size.width, size.height)) return
    val part = Rect().also(seen::roundOut)
    val (picture, area) = decode(data(), part, size, coarseness(back.mapRadius(1f)))
    Canvas(target).apply { concat(place) }.drawBitmap(picture, null, area, Paint(Paint.FILTER_BITMAP_FLAG))
    picture.recycle()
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

/**
 * How many pixels in a row may become one, when [pixels] of the picture lie in one of the screen. The
 * decoder knows only powers of two, and what is still too fine is made smaller while it is drawn.
 */
internal fun coarseness(pixels: Float): Int {
    var sample = 1
    while (sample * 2 <= pixels) sample *= 2
    return sample
}

private const val ADDRESS = "/image?id="
private val PICTURE = Regex("<img src=\"([^\"]+)\"")

/** The name of the picture that a page shows from [address], as [ContentBuilder.image] has written it. */
internal fun pictureOf(address: String): String? = address.takeIf { it.startsWith(ADDRESS) }?.let { URLDecoder.decode(it.removePrefix(ADDRESS), "UTF-8") }

/** Whether Android can draw the picture outside of a web page. */
internal fun isDrawable(picture: String) = !picture.endsWith(".svg", ignoreCase = true)

/** The pictures inside of the text of a book, in their order, as pages. An ornament that comes again and again is there once. */
class BookPictures(content: BookContent, private val read: (String) -> ByteArray?) : FixedPages {
    val names: List<String> = content.parts.flatMap { part -> PICTURE.findAll(part.html).mapNotNull { pictureOf(it.groupValues[1]) } }.filter(::isDrawable).distinct()
    private val sizes = HashMap<Int, SizeF>()

    override val pageCount: Int get() = names.size
    override val isArt get() = true

    fun data(page: Int): ByteArray = read(names[page])?.also { if (it.size > MAX_PICTURE_BYTES) throw IOException("The picture is too large") } ?: throw IOException("The book has no such picture")

    @Synchronized override fun size(page: Int): SizeF = whole(page) { sizes.getOrPut(page) { pictureSize(data(page).inputStream()) } }

    @Synchronized override fun draw(page: Int, target: Bitmap, place: Matrix) = whole(page) { drawPicture(size(page), target, place) { data(page) } }

    private fun <T> whole(page: Int, action: () -> T): T = try {
        action()
    } catch (e: RuntimeException) {
        throw IOException("Picture $page is damaged", e)
    }

    /** The pictures belong to the open book, which closes them. */
    override fun close() = Unit
}
