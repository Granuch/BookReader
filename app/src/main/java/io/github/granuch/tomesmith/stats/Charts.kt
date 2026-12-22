package io.github.granuch.tomesmith.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private const val QUARTER_MS = 15 * 60_000f

/** A day from midnight to midnight. The more of a quarter of an hour was read, the stronger is its color. */
@Composable
internal fun DayLine(day: DayTime, modifier: Modifier) {
    val empty = MaterialTheme.colorScheme.surfaceContainer
    val read = MaterialTheme.colorScheme.primary
    val gap = MaterialTheme.colorScheme.background
    Canvas(modifier) {
        drawRect(empty)
        val width = size.width / QUARTERS
        day.quarters.forEachIndexed { i, ms ->
            // A whole pixel more, so that neighbors do not leave a thin line between them.
            if (ms > 0) drawRect(read.copy(alpha = 0.35f + 0.65f * (ms / QUARTER_MS).coerceAtMost(1f)), Offset(i * width, 0f), Size(width + 1, size.height))
        }
        for (part in 1..3) drawRect(gap, Offset(size.width * part / 4 - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
    }
}

/** One line for every day, with its time in words. A tap leads to the day. */
@Composable
internal fun DayLines(days: List<DayTime>, name: (DayTime) -> String, value: @Composable (Long) -> String, isToday: (DayTime) -> Boolean, onDay: (DayTime) -> Unit) {
    // Wide enough for "10 h 45 min", also with a large font.
    val valueWidth = with(LocalDensity.current) { LocalTextStyle.current.fontSize.toDp() * 5.6f }
    Column {
        for (day in days) {
            Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).clickable { onDay(day) }, verticalAlignment = Alignment.CenterVertically) {
                Text(name(day), Modifier.width(NAME), fontWeight = if (isToday(day)) FontWeight.Bold else null)
                DayLine(day, Modifier.weight(1f).height(26.dp))
                Text(
                    text = if (day.readMs == 0L) "" else value(day.readMs),
                    modifier = Modifier.width(valueWidth).padding(start = 8.dp),
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                )
            }
        }
        Row {
            Spacer(Modifier.width(NAME))
            Scale(listOf("0:00", "6:00", "12:00", "18:00", "24:00"), Modifier.weight(1f))
            Spacer(Modifier.width(valueWidth))
        }
    }
}

private val NAME = 44.dp

/** Names at equal distances, the first and the last one at the ends. */
@Composable
internal fun Scale(names: List<String>, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        for (name in names) Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
    }
}

/** [name] is read aloud together with the time, [label] stands under some of the bars. */
internal class BarLook(val readMs: Long, val name: String, val label: String? = null, val onClick: (() -> Unit)? = null)

@Composable
internal fun Bars(bars: List<BarLook>, height: Int = 96) {
    val highest = bars.maxOf { it.readMs }.coerceAtLeast(1)
    Column {
        Row(Modifier.fillMaxWidth().height(height.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (bar in bars) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics { contentDescription = bar.name }
                        .then(if (bar.onClick != null) Modifier.clickable(onClick = bar.onClick) else Modifier),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    if (bar.readMs > 0) {
                        Box(
                            Modifier.fillMaxWidth().fillMaxHeight((bar.readMs.toFloat() / highest).coerceAtLeast(0.03f))
                                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)),
                        )
                    }
                }
            }
        }
        HorizontalDivider()
        if (bars.any { it.label != null }) {
            Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (bar in bars) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        // Wider than a thin bar, so it may reach over its neighbors, which have no label.
                        Text(
                            text = bar.label.orEmpty(),
                            modifier = Modifier.wrapContentWidth(unbounded = true),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}
