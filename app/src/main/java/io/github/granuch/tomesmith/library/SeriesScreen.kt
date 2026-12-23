package io.github.granuch.tomesmith.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.ReadingDao
import io.github.granuch.tomesmith.settings.LibraryGroup
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.duration
import java.io.File
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class SeriesViewModel(name: String, library: LibraryDao, reading: ReadingDao) : ViewModel() {
    /** Null until the data has arrived from the disk. */
    val state: StateFlow<SeriesDetails?> = combine(library.books(), reading.bookTimes()) { books, times -> seriesDetails(name, books, times.associate { it.bookId to it.readMs }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** The volumes of a series in their order, and how far the user is. */
@Composable
fun SeriesScreen(series: SeriesDetails, coverFile: (String) -> File, scan: ScanState, onOpen: (Long) -> Unit, onAbout: (Long) -> Unit, onBack: () -> Unit, contentPadding: PaddingValues) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        MenuButton(R.drawable.ic_back, R.string.back, onBack)
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            item(key = "top") {
                Column(Modifier.padding(bottom = 14.dp)) {
                    Text(series.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                    Text(stringResource(R.string.series_finished, series.finished, series.volumes), Modifier.padding(top = 8.dp))
                    if (series.readMs > 0) Text(stringResource(R.string.series_time, duration(series.readMs)), color = muted)
                    if (series.missing.isNotEmpty()) Text(stringResource(R.string.series_missing, rangesOf(series.missing)), color = muted)
                }
            }
            items(series.books, key = { it.id }) { book ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(book.seriesNumber?.let(::seriesNumber).orEmpty(), Modifier.widthIn(min = 34.dp).padding(end = 10.dp), color = muted, fontWeight = FontWeight.SemiBold)
                    Box(Modifier.weight(1f)) { BookLine(book, LibraryGroup.SERIES, coverFile, scan, onOpen, onAbout) }
                }
            }
        }
    }
}
