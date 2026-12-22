package io.github.granuch.tomesmith.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.duration
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** The weeks of a month. Days of the months around it are null. */
internal fun weeksOf(days: List<CalendarDay>, firstDay: DayOfWeek): List<List<CalendarDay?>> {
    val before = (days.first().date.dayOfWeek.value - firstDay.value + 7) % 7
    val cells = List(before) { null } + days
    return (cells + List((7 - cells.size % 7) % 7) { null }).chunked(7)
}

/**
 * Every day with its minutes. The bar below is as high as the time was long and has the colors of the
 * books; a tap leads to the day with their names.
 */
@Composable
internal fun Calendar(shown: PeriodStatistics, colors: Map<Long, Color>, locale: Locale, onDay: (LocalDate) -> Unit) {
    val longest = shown.calendar.maxOf { it.readMs }.coerceAtLeast(1)
    val spoken = DateTimeFormatter.ofPattern("d MMMM", locale)
    val weeks = weeksOf(shown.calendar, shown.firstDay)
    Column {
        Row(Modifier.padding(top = 8.dp, bottom = 6.dp)) {
            for (i in 0..6L) {
                Text(
                    text = shown.firstDay.plus(i).getDisplayName(TextStyle.SHORT, locale),
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        for (week in weeks) {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth()) {
                for (day in week) {
                    if (day == null) Box(Modifier.weight(1f)) else {
                        val words = stringResource(R.string.bar_value, spoken.format(day.date), duration(day.readMs))
                        Day(
                            day, longest, colors, isToday = day.date == shown.today,
                            modifier = Modifier.weight(1f).then(if (day.readMs > 0) Modifier.clickable { onDay(day.date) } else Modifier).clearAndSetSemantics {
                                contentDescription = words
                                if (day.readMs > 0) onClick { onDay(day.date); true }
                            },
                        )
                    }
                }
            }
        }
        HorizontalDivider()
        Text(stringResource(R.string.calendar_hint), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Day(day: CalendarDay, longest: Long, colors: Map<Long, Color>, isToday: Boolean, modifier: Modifier) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 5.dp, end = 4.dp, bottom = 4.dp), Arrangement.SpaceBetween) {
            Text(
                text = day.date.dayOfMonth.toString(),
                color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (isToday) FontWeight.Bold else null,
                maxLines = 1,
                style = MaterialTheme.typography.labelMedium,
            )
            val minutes = day.readMs / 60_000
            if (day.readMs > 0) Text(minutes.coerceAtLeast(1).toString(), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
        }
        Box(Modifier.fillMaxWidth().height(26.dp), contentAlignment = Alignment.BottomCenter) {
            if (day.readMs > 0) {
                Row(Modifier.fillMaxWidth().fillMaxHeight((day.readMs.toFloat() / longest).coerceAtLeast(0.12f)), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    for (book in day.books) Box(Modifier.weight(book.readMs.toFloat()).fillMaxHeight().background(colors[book.book.id] ?: MaterialTheme.colorScheme.primary))
                }
            }
        }
    }
}
