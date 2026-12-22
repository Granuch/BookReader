package io.github.granuch.tomesmith.stats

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

class StatisticsViewModel(reading: ReadingDao, library: LibraryDao) : ViewModel() {
    /** Null until the first data has arrived from the disk. */
    val state: StateFlow<Statistics?> = combine(reading.readTimes(), library.readBooks()) { times, books ->
        statistics(times, books, LocalDate.now(), WeekFields.of(Locale.getDefault()).firstDayOfWeek)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)
}
