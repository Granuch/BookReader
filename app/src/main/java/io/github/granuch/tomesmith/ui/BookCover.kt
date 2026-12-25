package io.github.granuch.tomesmith.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import java.io.File

private val BlockSpace = 14.dp

/**
 * The cover with the edge of the pages next to it, like a book lying on a table: a long book is
 * thicker, and the read part is filled with the accent color. [length] is in characters, or null
 * when it is not known yet. A cover that could not be loaded is tried again when [attempt] changes.
 */
@Composable
fun BookCover(cover: File?, title: String, authors: String?, id: Long, progress: Float, length: Int?, modifier: Modifier = Modifier, attempt: Any? = null) {
    val unread = MaterialTheme.colorScheme.pages
    val read = MaterialTheme.colorScheme.primary
    val thickness = if (length == null) 6.dp else (4 + length / 120_000).coerceAtMost(BlockSpace.value.toInt()).dp
    Box(
        modifier
            .drawBehind {
                // The block starts under the cover, so only its right corners are visible.
                val overlap = 4.dp.toPx()
                val corner = CornerRadius(2.dp.toPx())
                val top = 3.dp.toPx()
                val left = size.width - BlockSpace.toPx() - overlap
                val block = Size(thickness.toPx() + overlap, size.height - 2 * top)
                drawRoundRect(unread, Offset(left, top), block, corner)
                if (progress > 0f) {
                    clipRect(top = top + block.height * (1 - progress)) { drawRoundRect(read, Offset(left, top), block, corner) }
                }
            }
            .padding(end = BlockSpace)
            .aspectRatio(2f / 3f)
            .clip(MaterialTheme.shapes.extraSmall),
    ) {
        // The picture may be missing although the database knows its name, for example after a restore.
        var failed by remember(cover, attempt) { mutableStateOf(false) }
        if (cover == null || failed) {
            DrawnCover(title, authors, id)
        } else {
            // A white cover, such as the first page of a PDF, would have no edges on white.
            AsyncImage(cover, null, Modifier.fillMaxSize().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.extraSmall), contentScale = ContentScale.Crop, onError = { failed = true })
        }
    }
}

private class CoverColors(val paper: Color, val ink: Color)

private val PALE = Color(0xFFE5E1DA)

private val CoverPalette = listOf(
    CoverColors(Color(0xFFE9B93A), Color(0xFF2A2008)),
    CoverColors(Color(0xFF1C2440), Color(0xFFF2E3D5)),
    CoverColors(Color(0xFFB8402A), Color(0xFFFBEFE6)),
    CoverColors(Color(0xFF2F5D43), Color(0xFFEAF2DC)),
    CoverColors(Color(0xFF7FB9C4), Color(0xFF10303A)),
    CoverColors(Color(0xFF5B4A78), Color(0xFFF1ECF7)),
    CoverColors(PALE, Color(0xFF7A1420)),
)

/** What one remembers of a drawn cover: its paper, or the ink when the paper is almost white. */
internal fun drawnCoverColor(id: Long): Color = CoverPalette[id.mod(CoverPalette.size)].let { if (it.paper == PALE) it.ink else it.paper }

/** A cover for books that have none. The color depends on the id, so it never changes and neighbors differ. */
@Composable
private fun DrawnCover(title: String, authors: String?, id: Long) {
    val measurer = rememberTextMeasurer()
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val draw = drawnCover(measurer, size, title, authors, id)
            onDrawBehind(draw)
        },
    )
}

/** Lays out a cover of this [size]. The answer draws it. */
internal fun Density.drawnCover(measurer: TextMeasurer, size: Size, title: String, authors: String?, id: Long): DrawScope.() -> Unit {
    val colors = CoverPalette[id.mod(CoverPalette.size)]
    val margin = size.width * 0.09f
    val width = (size.width - 2 * margin).toInt().coerceAtLeast(1)
    // The longest word has to fit into one line; half of the font size is a wide letter.
    val longest = title.split(' ', '-').maxOf { it.length }.coerceAtLeast(1)
    val titleSize = (width / (longest * 0.54f)).coerceIn(size.width * 0.09f, size.width * 0.17f)
    val titleText = measurer.measure(
        text = title,
        style = TextStyle(colors.ink, titleSize.toSp(), FontWeight.Bold, fontFamily = InterfaceFont, lineHeight = 1.1.em),
        overflow = TextOverflow.Ellipsis,
        maxLines = 5,
        constraints = Constraints(maxWidth = width, maxHeight = (size.height * 0.62f).toInt()),
        density = this,
    )
    val authorText = authors?.let {
        measurer.measure(
            text = it,
            style = TextStyle(colors.ink, (size.width * 0.1f).toSp(), fontFamily = InterfaceFont, lineHeight = 1.15.em),
            overflow = TextOverflow.Ellipsis,
            maxLines = 2,
            constraints = Constraints(maxWidth = width),
            density = this,
        )
    }
    return {
        drawRect(colors.paper, size = size)
        drawText(titleText, topLeft = Offset(margin, margin))
        if (authorText != null) {
            val top = size.height - margin - authorText.size.height
            drawText(authorText, topLeft = Offset(margin, top))
            val line = top - margin * 0.7f
            drawLine(colors.ink, Offset(margin, line), Offset(size.width - margin, line), strokeWidth = 1.dp.toPx())
        }
    }
}
