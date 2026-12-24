package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import android.util.SizeF
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt

/** The part of a page that is shown, as parts of its width and its height. */
data class Crop(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    /** What holds this part and the [other] one. */
    fun with(other: Crop) = Crop(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))

    /** A little paper around the ink, and never so much cut off that a nearly empty page becomes huge. */
    fun roomy() = Crop(
        (left - ROOM).coerceIn(0f, MOST),
        (top - ROOM).coerceIn(0f, MOST),
        (right + ROOM).coerceIn(1 - MOST, 1f),
        (bottom + ROOM).coerceIn(1 - MOST, 1f),
    )

    companion object {
        val WHOLE = Crop(0f, 0f, 1f, 1f)
        private const val ROOM = 0.015f
        private const val MOST = 0.3f
    }
}

/**
 * Which part of a small picture of a page holds everything that is printed on it. Null for an empty page. A page
 * on dark paper is most likely a picture, which has no margins to cut off.
 */
internal fun inkOf(pixels: IntArray, width: Int, height: Int): Crop? {
    val light = IntArray(width * height) { i -> pixels[i].let { ((it shr 16 and 0xFF) * 54 + (it shr 8 and 0xFF) * 183 + (it and 0xFF) * 19) shr 8 } }
    // The paper of a scanned page is not white, but it is still the most frequent color.
    val counts = IntArray(256 / SHADES)
    for (one in light) counts[one / SHADES]++
    val usual = counts.indices.maxBy { counts[it] } * SHADES
    if (usual + SHADES / 2 < 128) return Crop.WHOLE
    // On a page that was never on paper, nearly every light dot is exactly the same, so also pale letters can be told from it.
    val exact = (usual until usual + SHADES).maxBy { shade -> light.count { it == shade } }
    val clean = light.count { it == exact } > light.count { abs(it - exact) <= CONTRAST } * CLEAN
    val paper = if (clean) exact else usual + SHADES / 2
    val contrast = if (clean) PALE else CONTRAST
    fun isInk(x: Int, y: Int) = x in 0 until width && y in 0 until height && abs(light[y * width + x] - paper) > contrast
    var left = width
    var top = height
    var right = -1
    var bottom = -1
    for (y in 0 until height) for (x in 0 until width) {
        // Inside of the known part there is nothing to find out.
        if (y in top..bottom && x in left..right || !isInk(x, y)) continue
        var near = 0
        for (dy in -1..1) for (dx in -1..1) if ((dx != 0 || dy != 0) && isInk(x + dx, y + dy)) near++
        // A single dark dot is dust on the glass of the scanner.
        if (near < 2) continue
        left = minOf(left, x)
        right = maxOf(right, x)
        top = minOf(top, y)
        bottom = maxOf(bottom, y)
    }
    if (right < 0) return null
    return Crop(left / width.toFloat(), top / height.toFloat(), (right + 1) / width.toFloat(), (bottom + 1) / height.toFloat())
}

private const val SHADES = 16
private const val CONTRAST = 40
private const val PALE = 8
private const val CLEAN = 0.9f

/**
 * The margins that nearly all pages have in one book. Left and right pages of a printed book differ, so
 * [even] and [odd] are the parts of pages with such an index. [width] and [height] belong to such a page. With them the
 * letters stay as large and the lines where they are from page to page, also when a chapter ends in the middle of one.
 */
data class UsualMargins(val width: Float, val height: Float, val even: Crop, val odd: Crop) {
    /** The part of a page to show. [ink] is what is printed on it, or null when it is empty. Nothing of it is ever cut off. */
    fun crop(page: Int, width: Float, height: Float, ink: Crop?): Crop {
        if (abs(width - this.width) > SAME || abs(height - this.height) > SAME) return ink?.roomy() ?: Crop.WHOLE
        val usual = if (page % 2 == 0) even else odd
        return ink?.roomy()?.with(usual) ?: usual
    }

    fun toList() = listOf(width, height).map { it.roundToInt().coerceAtLeast(1) } + listOf(even, odd).flatMap { listOf(it.left, it.top, it.right, it.bottom) }.map { 1 + (it * PARTS).roundToInt() }

    companion object {
        /** In the unit of the page; what is saved is rounded. */
        private const val SAME = 1.5f
        private const val PARTS = 10_000f

        /** The opposite of [toList]; null for anything else. */
        fun of(saved: List<Int>): UsualMargins? {
            if (saved.size != 10) return null
            val crops = saved.drop(2).map { (it - 1) / PARTS }.chunked(4).map { (left, top, right, bottom) -> Crop(left, top, right, bottom) }
            if (crops.any { it.left !in 0f..<it.right || it.top !in 0f..<it.bottom || it.right > 1 || it.bottom > 1 }) return null
            return UsualMargins(saved[0].toFloat(), saved[1].toFloat(), crops[0], crops[1])
        }
    }
}

/** Of four pages, three may have a larger margin than this: a picture that fills one page does not decide about all. */
internal fun usualCrop(inks: List<Crop>): Crop {
    if (inks.isEmpty()) return Crop.WHOLE
    fun usual(margin: (Crop) -> Float) = inks.map(margin).sorted()[(inks.size - 1) / 4]
    return Crop(usual { it.left }, usual { it.top }, 1 - usual { 1 - it.right }, 1 - usual { 1 - it.bottom }).roomy()
}

/** Pairs of pages from all over a book, those in the middle first: the first and the last pages often look different. */
internal fun samplePages(count: Int): List<Int> =
    if (count <= 3 * SAMPLES.size) (0 until count).toList() else SAMPLES.flatMap { part -> (count * part / 100).let { listOf(it, it + 1) } }

private val SAMPLES = listOf(50, 35, 65, 20, 80)

/** What is printed on a page. Throws [IOException] for a damaged one. */
internal fun FixedPages.ink(page: Int, size: SizeF = size(page)): Crop? {
    val scale = INK_WIDTH / size.width
    // A page that is not much higher than usual. Nobody would crop anything else.
    val height = (size.height * scale).roundToInt()
    if (height !in 1..4 * INK_WIDTH) return Crop.WHOLE
    val picture = Bitmap.createBitmap(INK_WIDTH, height, Bitmap.Config.ARGB_8888)
    draw(page, picture, Matrix().apply { setScale(scale, scale) })
    val pixels = IntArray(INK_WIDTH * height)
    picture.getPixels(pixels, 0, INK_WIDTH, 0, 0, INK_WIDTH, height)
    picture.recycle()
    return inkOf(pixels, INK_WIDTH, height)
}

private const val INK_WIDTH = 300

/** Looks at a few pages, but not longer than about [limitMs]: somebody is waiting for the first page. */
internal fun FixedPages.usualMargins(limitMs: Long = 900): UsualMargins {
    val began = System.nanoTime()
    val seen = ArrayList<Triple<Int, SizeF, Crop>>()
    for ((i, page) in samplePages(pageCount).withIndex()) {
        // Both kinds of pages have to be there.
        if (i >= 2 && i % 2 == 0 && System.nanoTime() - began > limitMs * 1_000_000) break
        try {
            val size = size(page)
            ink(page, size)?.let { seen += Triple(page, size, it) }
        } catch (e: IOException) {
            Log.w("Margins", "A page is damaged, the others may still be fine", e)
        }
    }
    val size = seen.groupBy { (_, size) -> size.width.roundToInt() to size.height.roundToInt() }.values.maxByOrNull { it.size }?.first()?.second ?: return UsualMargins(1f, 1f, Crop.WHOLE, Crop.WHOLE)
    val same = seen.filter { (_, other) -> abs(other.width - size.width) < 1 && abs(other.height - size.height) < 1 }
    val (even, odd) = listOf(0, 1).map { side -> same.filter { it.first % 2 == side }.map { it.third } }
    // A leaflet with a single page has only one kind.
    return UsualMargins(size.width, size.height, usualCrop(even.ifEmpty { odd }), usualCrop(odd.ifEmpty { even }))
}
