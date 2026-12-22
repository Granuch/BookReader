package com.bookreader.app.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bookreader.app.R
import com.bookreader.app.data.BookStatus
import com.bookreader.app.library.percent
import com.bookreader.app.library.progress
import com.bookreader.app.ui.BookCover
import com.bookreader.app.ui.ScreenHeader
import java.io.File
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun StatisticsScreen(state: Statistics, coverFile: (String) -> File, contentPadding: PaddingValues) {
    Column(Modifier.padding(top = contentPadding.calculateTopPadding())) {
        ScreenHeader(stringResource(R.string.tab_statistics), Modifier.padding(horizontal = 20.dp))
        if (state.totalMs == 0L) {
            Text(stringResource(R.string.no_statistics), Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp)) {
            item(key = "summary") {
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Total(state.todayMs, stringResource(R.string.time_today), Modifier.weight(1f))
                    Total(state.weekMs, stringResource(R.string.time_week), Modifier.weight(1f))
                    Total(state.totalMs, stringResource(R.string.time_total), Modifier.weight(1f))
                }
                Heading(stringResource(R.string.week_by_day))
                Week(state)
                Heading(stringResource(R.string.time_by_book))
            }
            items(state.books, key = { it.book.id }) { BookRow(it, coverFile) }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(top = 28.dp, bottom = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun Total(time: Long, label: String, modifier: Modifier) {
    Column(modifier) {
        Text(duration(time), style = MaterialTheme.typography.titleLarge)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One row for each day, so that the times are easy to read and never overlap. */
@Composable
private fun Week(state: Statistics) {
    val locale = Locale.forLanguageTag(stringResource(R.string.language))
    val longest = state.week.maxOf { it.readMs }.coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (day in state.week) {
            Row(Modifier.fillMaxWidth().heightIn(min = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale),
                    modifier = Modifier.width(48.dp),
                    fontWeight = if (day.date == state.today) FontWeight.Bold else null,
                )
                Box(Modifier.weight(1f).height(18.dp).background(MaterialTheme.colorScheme.surfaceContainer)) {
                    if (day.readMs > 0) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth((day.readMs.toFloat() / longest).coerceAtLeast(0.01f)).background(MaterialTheme.colorScheme.primary))
                    }
                }
                Text(
                    text = if (day.readMs == 0L) "" else duration(day.readMs),
                    modifier = Modifier.width(96.dp).padding(start = 12.dp),
                    maxLines = 1,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun BookRow(item: BookTime, coverFile: (String) -> File) {
    val book = item.book
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BookCover(book.coverFile?.let(coverFile), book.title, book.authors, book.id, book.progress, book.length, Modifier.width(50.dp))
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(
                text = if (book.status == BookStatus.FINISHED) stringResource(R.string.finished) else stringResource(R.string.percent_read, book.percent),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(duration(item.readMs), Modifier.padding(start = 12.dp), fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun duration(ms: Long): String {
    val minutes = (ms / 60_000).toInt()
    return when {
        ms == 0L -> stringResource(R.string.minutes, 0)
        minutes == 0 -> stringResource(R.string.less_than_minute)
        minutes < 60 -> stringResource(R.string.minutes, minutes)
        minutes % 60 == 0 -> stringResource(R.string.hours, minutes / 60)
        else -> stringResource(R.string.hours_minutes, minutes / 60, minutes % 60)
    }
}
