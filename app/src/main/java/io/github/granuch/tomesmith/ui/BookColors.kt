package io.github.granuch.tomesmith.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.WorkerThread
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import io.github.granuch.tomesmith.data.LibraryBook
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A color for every book, taken from its cover, so that a mark in a chart leads to the book. */
@Composable
internal fun bookColors(books: List<LibraryBook>, coverFile: (String) -> File): Map<Long, Color> {
    val dark = isSystemInDarkTheme()
    val ids = books.map { it.id to it.coverFile }
    val fromPictures by produceState(emptyMap<Long, Color>(), ids) {
        value = withContext(Dispatchers.IO) { ids.mapNotNull { (id, cover) -> cover?.let { pictureColor(coverFile(it)) }?.let { id to it } }.toMap() }
    }
    return books.associate { it.id to visible(fromPictures[it.id] ?: drawnCoverColor(it.id), dark) }
}

/** The average of the colorful parts of a picture. A grey or missing one has none. */
@WorkerThread
private fun pictureColor(file: File): Color? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val options = BitmapFactory.Options().apply { inSampleSize = (bounds.outWidth / 32).coerceAtLeast(1) }
    val picture = BitmapFactory.decodeFile(file.path, options) ?: return null
    return colorOf(IntArray(picture.width * picture.height).also { picture.copyPixels(it) })
}

private fun Bitmap.copyPixels(target: IntArray) = getPixels(target, 0, width, 0, 0, width, height)

/** Weighted by saturation: a small red title on a grey picture is what one remembers. */
internal fun colorOf(pixels: IntArray): Color? {
    var red = 0.0
    var green = 0.0
    var blue = 0.0
    var sum = 0.0
    for (pixel in pixels) {
        val r = pixel shr 16 and 0xFF
        val g = pixel shr 8 and 0xFF
        val b = pixel and 0xFF
        val spread = (maxOf(r, g, b) - minOf(r, g, b)) / 255.0
        if (spread < 0.15) continue
        val weight = spread * spread
        red += r * weight
        green += g * weight
        blue += b * weight
        sum += weight
    }
    if (sum == 0.0 || sum < pixels.size * 0.0005) return null
    return Color((red / sum).toInt(), (green / sum).toInt(), (blue / sum).toInt())
}

/** Neither lost on white nor on the dark background. */
private fun visible(color: Color, dark: Boolean): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color.toArgb(), hsl)
    hsl[2] = if (dark) hsl[2].coerceIn(0.45f, 0.75f) else hsl[2].coerceIn(0.2f, 0.6f)
    return Color(ColorUtils.HSLToColor(hsl))
}
