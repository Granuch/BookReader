package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import android.util.SizeF
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import kotlin.math.roundToInt

/**
 * A book whose pages are finished pictures: a PDF or a comic. One page counts as one character, so
 * places, percentages and statistics work as in every other book.
 *
 * The calls wait for each other, because decoding two pages at once needs too much memory. None
 * belongs to the main thread.
 */
interface FixedPages : Closeable {
    val pageCount: Int

    /** Drawn by an artist: the colors are never changed, and a page is always shown whole at first. */
    val isArt: Boolean

    /** Whether this version of Android can tell the letters of a page. */
    val hasLetters: Boolean get() = false

    /**
     * The letters of a page as the file counts them. Null stands for what has no ink, such as a space. A page
     * that was scanned has none at all.
     */
    fun letters(page: Int): List<PageLetter?> = emptyList()

    /** The words of a page with the breaks of its lines. Found much faster than [letters], but without their places. */
    fun text(page: Int): String = ""

    /** The places of a page that lead somewhere. */
    fun links(page: Int): List<PageLink> = emptyList()

    /** In any unit, as long as [draw] uses the same one. Throws [IOException] for a damaged page. */
    fun size(page: Int): SizeF

    /** Draws a page on white paper. [place] leads from the unit of [size] to the pixels of [target]. */
    fun draw(page: Int, target: Bitmap, place: Matrix)
}

/**
 * A letter of a finished page and where its ink is, in the unit of [FixedPages.size]. [endsLine] is true for a
 * hyphen that divides a word at the end of a line.
 */
class PageLetter(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float, val endsLine: Boolean = false) {
    fun isAt(other: PageLetter) = left == other.left && top == other.top && right == other.right && bottom == other.bottom
}

/** The lines of the first pages, of some in the middle and of the last one: reading all of them would take minutes. */
internal fun FixedPages.someLines(): List<String> {
    val middle = (1..MIDDLE_PAGES).map { pageCount / 4 + it * pageCount / 2 / (MIDDLE_PAGES + 1) }
    return ((0 until FIRST_PAGES) + middle + (pageCount - 1)).filter { it in 0 until pageCount }.distinct().sorted().flatMap { page ->
        try {
            linesOf(letters(page))
        } catch (e: IOException) {
            Log.w("FixedPages", "A page is damaged, the others may still be fine", e)
            emptyList()
        }
    }
}

/** A letter below the one before it begins a line. Lines that go on are joined, so that sentences stay whole. */
internal fun linesOf(letters: List<PageLetter?>): List<String> {
    val lines = ArrayList<StringBuilder>()
    var last: PageLetter? = null
    var space = false
    for (letter in letters) {
        if (letter == null) {
            space = true
            continue
        }
        val before = last
        if (before == null || letter.top >= before.bottom || letter.bottom <= before.top) {
            // A small gap to a full line means the same paragraph.
            val goesOn = before != null && lines.last().length > FULL_LINE && letter.top >= before.bottom && letter.top - before.bottom < 1.5f * (before.bottom - before.top).coerceAtLeast(letter.bottom - letter.top)
            if (goesOn) { if (!before.endsLine) lines.last().append(' ') } else lines += StringBuilder()
        } else if (space) {
            lines.last().append(' ')
        }
        if (!letter.endsLine) lines.last().append(letter.text)
        last = letter
        space = false
    }
    return lines.map { it.toString() }
}

private const val FIRST_PAGES = 6
private const val MIDDLE_PAGES = 6
private const val FULL_LINE = 45

/** Without text: only the number of pages counts. */
internal fun FixedPages.content(chapters: List<Chapter> = emptyList(), language: String? = null) =
    BookContent(List(pageCount) { BookPart("", it, 1) }, chapters, emptyMap(), emptyMap(), language)

/** The first page as a JPEG, or null when it is damaged; the other pages may still be fine. */
internal fun FixedPages.cover(): ByteArray? {
    val picture = try {
        val size = size(0)
        val scale = COVER_WIDTH / size.width
        val height = (size.height * scale).roundToInt().coerceIn(1, 3 * COVER_WIDTH)
        Bitmap.createBitmap(COVER_WIDTH, height, Bitmap.Config.ARGB_8888).also { draw(0, it, Matrix().apply { setScale(scale, scale) }) }
    } catch (e: IOException) {
        Log.w("FixedPages", "The first page cannot be the cover", e)
        return null
    }
    return ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
}

private const val COVER_WIDTH = 480
