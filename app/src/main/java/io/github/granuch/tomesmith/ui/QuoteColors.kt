package io.github.granuch.tomesmith.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.QuoteColor

/** How a quote is marked: with [fill] behind its words, and with a [line] beside them in a list or below them when there is a note. */
class QuoteInk(val line: Int, val fill: Int)

/** Blue is the [accent] of the page. Yellow is the palest color on light paper, so there it has to be the strongest. */
fun quoteInk(color: QuoteColor, accent: Int, dark: Boolean): QuoteInk = when (color) {
    QuoteColor.BLUE -> ink(accent, if (dark) 0x38 else 0x26)
    QuoteColor.YELLOW -> if (dark) ink(0xE8BE4A, 0x38) else QuoteInk(0xFFCB9100.toInt(), 0x66F5C518)
    QuoteColor.GREEN -> if (dark) ink(0x6CC48D, 0x36) else ink(0x1F8A4C, 0x33)
    QuoteColor.RED -> if (dark) ink(0xF0857D, 0x3A) else ink(0xC43C35, 0x2E)
}

private fun ink(color: Int, alpha: Int): QuoteInk = (color and 0xFFFFFF).let { QuoteInk(it or (0xFF shl 24), it or (alpha shl 24)) }

val ColorScheme.isDark: Boolean get() = background.luminance() < 0.5f

fun ColorScheme.quoteLine(color: QuoteColor): Color = Color(quoteInk(color, primary.toArgb(), isDark).line)

@get:StringRes
internal val QuoteColor.label: Int
    get() = when (this) {
        QuoteColor.BLUE -> R.string.color_blue
        QuoteColor.YELLOW -> R.string.color_yellow
        QuoteColor.GREEN -> R.string.color_green
        QuoteColor.RED -> R.string.color_red
    }

/** The [colors] to choose from, side by side. The [chosen] one has a ring around it. */
@Composable
fun QuoteColors(colors: List<QuoteColor>, chosen: QuoteColor?, onChoose: (QuoteColor) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.selectableGroup()) {
        val ring = MaterialTheme.colorScheme.onSurface
        for (color in colors) {
            val name = stringResource(color.label)
            val line = MaterialTheme.colorScheme.quoteLine(color)
            Box(
                Modifier.size(48.dp).selectable(color == chosen, role = Role.RadioButton, onClick = { onChoose(color) }).semantics { contentDescription = name }.drawBehind {
                    drawCircle(line, radius = 10.dp.toPx())
                    if (color == chosen) drawCircle(ring, radius = 14.dp.toPx(), style = Stroke(2.dp.toPx()))
                },
            )
        }
    }
}
