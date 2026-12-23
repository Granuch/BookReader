package io.github.granuch.tomesmith.stats

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.ReadingDao
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [shown] is null when nothing was ever read. */
class StatisticsState(val span: Span, val shown: PeriodStatistics?, val totalMs: Long, val current: List<CurrentBook>)

class StatisticsViewModel(private val reading: ReadingDao, library: LibraryDao, private val saved: SavedStateHandle) : ViewModel() {
    private val span = saved.getStateFlow(SPAN, Span.WEEK.name)

    /** A day in the period that is shown; null follows the calendar, also after midnight. */
    private val day = saved.getStateFlow<Long?>(DAY, null)

    private val history = combine(reading.readTimes(), library.readBooks(), reading.sessionTimes(), reading.paces(), reading.finishes(), ::History)

    /** Null until the first data has arrived from the disk. */
    val state: StateFlow<StatisticsState?> = combine(history, span, day) { history, name, day ->
        val span = Span.valueOf(name)
        val today = LocalDate.now()
        val firstDay = WeekFields.of(Locale.getDefault()).firstDayOfWeek
        val period = periodOf(span, day?.let(LocalDate::ofEpochDay) ?: today, firstDay)
        StatisticsState(span, if (history.totalMs == 0L) null else history.statistics(period, today, firstDay), history.totalMs, history.current(today))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Another length keeps the day: from a week in October to that October. */
    fun choose(span: Span) {
        saved[SPAN] = span.name
    }

    fun move(steps: Int) {
        state.value?.shown?.let { show(it.period.span, it.period.moved(steps)) }
    }

    fun show(span: Span, date: LocalDate) {
        saved[SPAN] = span.name
        saved[DAY] = date.takeIf { it != LocalDate.now() }?.toEpochDay()
    }

    fun delete(session: Session) {
        viewModelScope.launch { reading.deleteSession(session.id) }
    }

    private companion object {
        const val SPAN = "span"
        const val DAY = "day"
    }
}
