package io.github.granuch.tomesmith.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.library.percent
import io.github.granuch.tomesmith.library.progress
import io.github.granuch.tomesmith.library.thickness
import io.github.granuch.tomesmith.ui.BookCover
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.TextTabs
import io.github.granuch.tomesmith.ui.bookColors
import io.github.granuch.tomesmith.ui.duration
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun StatisticsScreen(
    state: StatisticsState,
    coverFile: (String) -> File,
    onSpan: (Span) -> Unit,
    onMove: (Int) -> Unit,
    onShow: (Span, LocalDate) -> Unit,
    contentPadding: PaddingValues,
) {
    val locale = Locale.forLanguageTag(stringResource(R.string.language))
    Column(Modifier.padding(top = contentPadding.calculateTopPadding())) {
        ScreenHeader(stringResource(R.string.tab_statistics), Modifier.padding(horizontal = 20.dp))
        val shown = state.shown
        if (shown == null) {
            Text(stringResource(R.string.no_statistics), Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        TextTabs(Span.entries.map { stringResource(it.label) }, state.span.ordinal) { onSpan(Span.entries[it]) }
        val isCalendar = shown.period.span == Span.CALENDAR
        val colors = if (isCalendar) bookColors(shown.books.map { it.book }, coverFile) else emptyMap()
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp)) {
            item(key = "charts") {
                PeriodLine(shown, locale, onMove)
                if (shown.readMs == 0L) {
                    Text(stringResource(R.string.period_empty), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Totals(shown)
                    if (isCalendar) Calendar(shown, colors, locale) { onShow(Span.DAY, it) } else Charts(shown, locale, onShow)
                }
            }
            if (shown.sessions.isNotEmpty() && !isCalendar) {
                item(key = "sessions") {
                    Heading(stringResource(if (shown.period.span == Span.DAY) R.string.sessions_of_day else R.string.sessions_longest))
                    for (session in shown.sessions) SessionLine(session, shown.period.span, locale)
                }
            }
            if (shown.books.isNotEmpty()) {
                item(key = "books") { Heading(stringResource(R.string.time_by_book)) }
                items(shown.books, key = { it.book.id }) { BookRow(it, coverFile, colors[it.book.id]) }
            }
            if (shown.period.span == Span.YEAR) {
                item(key = "ever") {
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.time_ever))
                        Text(duration(state.totalMs), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** The dates that are shown, and the way to earlier and later ones. */
@Composable
private fun PeriodLine(shown: PeriodStatistics, locale: Locale, onMove: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        MenuButton(R.drawable.ic_earlier, R.string.period_earlier, { onMove(-1) }, shown.hasEarlier)
        Text(
            text = if (shown.period.span == Span.DAY && shown.period.start == shown.today) stringResource(R.string.today) else nameOf(shown.period, shown.today, locale),
            modifier = Modifier.weight(1f).semantics { heading() },
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
        )
        MenuButton(R.drawable.ic_later, R.string.period_later, { onMove(1) }, shown.hasLater)
    }
}

@Composable
private fun Totals(shown: PeriodStatistics) {
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Total(duration(shown.readMs), stringResource(R.string.time_read), Modifier.weight(1f))
        if (shown.period.span == Span.DAY) {
            Total(duration(shown.sessions.maxOfOrNull { it.readMs } ?: 0), stringResource(R.string.session_longest), Modifier.weight(1f))
            Total(shown.sessions.size.toString(), pluralStringResource(R.plurals.sessions_count, shown.sessions.size), Modifier.weight(1f))
        } else {
            Total(duration(shown.perReadingDayMs), stringResource(R.string.time_per_day), Modifier.weight(1f))
            Total(stringResource(R.string.days_of, shown.readingDays, shown.pastDays), pluralStringResource(R.plurals.days_with_book, shown.pastDays), Modifier.weight(1f))
        }
    }
}

@Composable
private fun Total(value: String, label: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Charts(shown: PeriodStatistics, locale: Locale, onShow: (Span, LocalDate) -> Unit) {
    val span = shown.period.span
    if (span == Span.DAY) {
        Heading(stringResource(R.string.when_read))
        DayLine(shown.days.single(), Modifier.fillMaxWidth().height(34.dp))
        Scale(listOf("0:00", "6:00", "12:00", "18:00", "24:00"), Modifier)
        return
    }
    if (span == Span.WEEK) {
        Heading(stringResource(R.string.when_read))
        DayLines(
            days = shown.days,
            name = { it.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) },
            value = { duration(it) },
            isToday = { it.date == shown.today },
            onDay = { onShow(Span.DAY, it.date) },
        )
    } else {
        Heading(stringResource(if (span == Span.MONTH) R.string.by_day else R.string.by_month), stringResource(R.string.chart_highest, duration(shown.bars.maxOf { it.readMs })))
        val names = DateTimeFormatter.ofPattern(if (span == Span.MONTH) "d MMMM" else "LLLL", locale)
        Bars(
            shown.bars.map { bar ->
                val date = bar.start.toLocalDate()
                BarLook(
                    readMs = bar.readMs,
                    name = stringResource(R.string.bar_value, names.format(date), duration(bar.readMs)),
                    label = when {
                        span == Span.YEAR -> date.month.getDisplayName(TextStyle.NARROW_STANDALONE, locale)
                        date.dayOfMonth % 7 == 1 -> date.dayOfMonth.toString()
                        else -> null
                    },
                    onClick = if (bar.readMs == 0L) null else ({ onShow(if (span == Span.MONTH) Span.DAY else Span.MONTH, date) }),
                )
            },
        )
    }
    Heading(stringResource(R.string.time_of_day), stringResource(R.string.chart_highest, duration(shown.hours.max())))
    // The night belongs to the evening before it.
    val hours = List(24) { (it + MORNING) % 24 }
    Bars(hours.map { hour -> BarLook(shown.hours[hour], stringResource(R.string.bar_value, "$hour:00", duration(shown.hours[hour]))) }, height = 64)
    Scale(List(5) { "${(MORNING + 6 * it) % 24}:00" }, Modifier)
}

private const val MORNING = 5

@Composable
private fun SessionLine(session: Session, span: Span, locale: Locale) {
    val pattern = if (span == Span.DAY) "H:mm" else if (span == Span.YEAR) "d MMM" else "EEE d MMM"
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(DateTimeFormatter.ofPattern(pattern, locale).format(session.start), Modifier.width(if (span == Span.DAY) 56.dp else 92.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(session.book.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(duration(session.readMs), Modifier.padding(start = 12.dp), fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Heading(text: String, note: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text, Modifier.alignByBaseline().semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (note != null) Text(note, Modifier.alignByBaseline(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun BookRow(item: BookTime, coverFile: (String) -> File, mark: Color?) {
    val book = item.book
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // The same color as in the calendar.
        if (mark != null) Box(Modifier.padding(end = 10.dp).size(width = 6.dp, height = 44.dp).background(mark))
        BookCover(book.coverFile?.let(coverFile), book.title, book.authors, book.id, book.progress, book.thickness, Modifier.width(50.dp))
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

private val Span.label: Int
    get() = when (this) {
        Span.DAY -> R.string.span_day
        Span.WEEK -> R.string.span_week
        Span.MONTH -> R.string.span_month
        Span.YEAR -> R.string.span_year
        Span.CALENDAR -> R.string.span_calendar
    }
