package io.github.granuch.tomesmith.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.WorkerThread
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.ui.InterfaceFont
import io.github.granuch.tomesmith.ui.drawnCover
import io.github.granuch.tomesmith.ui.pageText
import io.github.granuch.tomesmith.ui.pages
import io.github.granuch.tomesmith.ui.quoteLine
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Longer ones would become a strip that nobody can read on a phone. */
internal const val LONGEST_QUOTE_PICTURE = 1_000

/** The book under the words. Without a readable [cover] it gets the one that the library draws. */
internal class QuotedBook(val id: Long, val title: String, val authors: String?, val cover: File?)

// All sizes are pixels of the picture, which is the same on every phone.
private const val WIDTH = 1080
private const val MARGIN = 96f
private const val INDENT = 44f
private const val LINE = 7f
private const val GAP = 64f
private val COVER = Size(140f, 210f)

/** Draws [words] and the [book] they come from in the [colors] of the page. At least a square, higher when the words need it. */
@WorkerThread
internal fun quotePicture(context: Context, words: String, book: QuotedBook, color: QuoteColor, colors: ColorScheme): Bitmap {
    val density = Density(1f)
    val measurer = TextMeasurer(createFontFamilyResolver(context), LocaleList(context.resources.configuration.locales[0].toLanguageTag()), density, LayoutDirection.Ltr, cacheSize = 0)
    fun measure(text: String, style: TextStyle, width: Float, lines: Int = Int.MAX_VALUE) =
        measurer.measure(text, style, TextOverflow.Ellipsis, maxLines = lines, constraints = Constraints(maxWidth = width.toInt()))
    val size = if (words.length < 120) 64 else if (words.length < 350) 50 else 42
    // Literata has its own shapes of the letters for large print.
    val letters = FontFamily(Font("fonts/literata.ttf", context.assets, variationSettings = FontVariation.Settings(FontWeight.Normal, FontStyle.Normal, FontVariation.Setting("opsz", size.toFloat()))))
    val quote = measure(words, TextStyle(colors.pageText, size.sp, fontFamily = letters, lineHeight = 1.42.em), WIDTH - 2 * MARGIN - INDENT)
    val besideCover = COVER.width + 56
    val title = measure(book.title, TextStyle(colors.onBackground, 40.sp, FontWeight.Bold, fontFamily = InterfaceFont, lineHeight = 1.15.em), WIDTH - 2 * MARGIN - besideCover, lines = 3)
    val authors = book.authors?.let { measure(it, TextStyle(colors.onSurfaceVariant, 36.sp, fontFamily = InterfaceFont, lineHeight = 1.2.em), WIDTH - 2 * MARGIN - besideCover, lines = 1) }
    val height = max(WIDTH, (2 * MARGIN + quote.size.height + GAP + COVER.height).roundToInt())
    val picture = ImageBitmap(WIDTH, height)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(picture), Size(WIDTH.toFloat(), height.toFloat())) {
        drawRect(colors.background)
        val foot = height - MARGIN - COVER.height
        val top = MARGIN + (foot - GAP - MARGIN - quote.size.height) / 2
        drawRect(colors.quoteLine(color), Offset(MARGIN, top + LINE), Size(LINE, quote.size.height - 2 * LINE))
        drawText(quote, topLeft = Offset(MARGIN + INDENT, top))
        translate(MARGIN, foot) {
            cover(measurer, book, colors)
            val text = title.size.height + (authors?.size?.height ?: 0)
            val y = (COVER.height - text) / 2
            drawText(title, topLeft = Offset(besideCover, y))
            authors?.let { drawText(it, topLeft = Offset(besideCover, y + title.size.height)) }
        }
    }
    return picture.asAndroidBitmap()
}

/** With the pages at its side, as in the library. */
private fun DrawScope.cover(measurer: TextMeasurer, book: QuotedBook, colors: ColorScheme) {
    drawRect(colors.pages, Offset(COVER.width, 5f), Size(14f, COVER.height - 10))
    val picture = book.cover?.let { BitmapFactory.decodeFile(it.path) }?.asImageBitmap() ?: return drawnCover(measurer, COVER, book.title, book.authors, book.id)(this)
    // The middle of a picture that is wider or higher than a cover.
    val scale = minOf(picture.width / COVER.width, picture.height / COVER.height)
    val part = IntSize((COVER.width * scale).toInt().coerceAtLeast(1), (COVER.height * scale).toInt().coerceAtLeast(1))
    drawImage(picture, IntOffset((picture.width - part.width) / 2, (picture.height - part.height) / 2), part, dstSize = IntSize(COVER.width.toInt(), COVER.height.toInt()))
    // A white cover would have no edges on white.
    drawRect(colors.outlineVariant, Offset(0.5f, 0.5f), Size(COVER.width - 1, COVER.height - 1), style = Stroke(1f))
}

internal fun pictureFile(folder: File, picture: Bitmap): Pair<File, String> =
    File(folder, "quote.png").apply { outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } } to "image/png"
