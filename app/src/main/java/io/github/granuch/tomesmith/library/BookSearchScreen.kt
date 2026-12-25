package io.github.granuch.tomesmith.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.book.LengthUnit
import io.github.granuch.tomesmith.book.SearchHit
import io.github.granuch.tomesmith.book.unit
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.reader.FoundWords
import io.github.granuch.tomesmith.reader.percentOf
import kotlinx.coroutines.delay

/** How many places of a book are shown before somebody asks for all of them. */
private const val FEW = 3

/** The places in the texts of all books. [query] is what the search began with; [state] is null while there is nothing to look for. */
@Composable
fun BookSearchScreen(query: String, state: BookSearchState?, onSearch: (String) -> Unit, onOpen: (bookId: Long, query: String, hit: SearchHit) -> Unit, onBack: () -> Unit, contentPadding: PaddingValues) {
    val direction = LocalLayoutDirection.current
    val words = rememberTextFieldState(query)
    val latestOnSearch by rememberUpdatedState(onSearch)
    LaunchedEffect(words.text.toString()) {
        // Every search reads all the books again, so it waits until the word is complete.
        delay(700)
        latestOnSearch(words.text.toString())
    }
    var open by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().padding(start = contentPadding.calculateStartPadding(direction), top = contentPadding.calculateTopPadding(), end = contentPadding.calculateEndPadding(direction))) {
        SearchRow(words, stringResource(R.string.search_books), onBack)
        HorizontalDivider()
        if (state == null) return@Column
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 24.dp)) {
            item(key = "top") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(
                        text = when {
                            state.running -> stringResource(R.string.search_books_running, state.done, state.total, state.places)
                            state.found.isEmpty() -> stringResource(R.string.search_nothing)
                            else -> pluralStringResource(R.plurals.search_found, state.places, state.places) + " \u00B7 " + pluralStringResource(R.plurals.book_count, state.found.size, state.found.size)
                        },
                        color = muted,
                    )
                    if (!state.running && state.skipped > 0) Text(pluralStringResource(R.plurals.search_books_skipped, state.skipped, state.skipped), color = muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            for (group in state.found) {
                val whole = group.book.id in open
                item(key = "book ${group.book.id}", contentType = "book") { BookName(group) }
                items(if (whole) group.hits else group.hits.take(FEW), key = { "${group.book.id} ${it.start} ${it.nth}" }, contentType = { "place" }) { hit ->
                    Column(Modifier.fillMaxWidth().clickable { onOpen(group.book.id, state.query, hit) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        FoundWords(hit)
                        placeOf(group.book, hit)?.let { Text(it, color = muted, style = MaterialTheme.typography.labelMedium) }
                    }
                }
                if (!whole && group.hits.size > FEW) item(key = "more ${group.book.id}", contentType = "more") {
                    TextButton({ open = open + group.book.id }, Modifier.padding(start = 8.dp)) { Text(stringResource(if (group.complete) R.string.search_books_all else R.string.search_books_first, group.hits.size)) }
                }
            }
        }
    }
}

@Composable
private fun BookName(group: FoundInBook) {
    Column(Modifier.padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 4.dp)) {
        Text(group.book.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        group.book.authors?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Null for a text that was never opened: nobody knows its length yet. */
@Composable
private fun placeOf(book: LibraryBook, hit: SearchHit): String? =
    if (book.format.unit != LengthUnit.CHARACTERS) stringResource(R.string.page_number, hit.start + 1) else book.length?.takeIf { it > 0 }?.let { stringResource(R.string.percent, percentOf(hit.start, it)) }
