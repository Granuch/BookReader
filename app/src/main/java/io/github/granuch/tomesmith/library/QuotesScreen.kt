package io.github.granuch.tomesmith.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.data.QuoteEntity
import io.github.granuch.tomesmith.reader.QuoteRow
import io.github.granuch.tomesmith.reader.percentOf
import io.github.granuch.tomesmith.reader.share
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.QuoteColors
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.dateAndTime

/** Quotes under the names of their books. [onBack] is null when this is a tab and not the page of one book. */
@Composable
fun QuotesScreen(all: List<BookQuotes>, onOpen: (bookId: Long, offset: Int) -> Unit, onRemove: (Long) -> Unit, onBack: (() -> Unit)?, contentPadding: PaddingValues) {
    val direction = LocalLayoutDirection.current
    var chosen by rememberSaveable { mutableStateOf<QuoteColor?>(null) }
    val colors = remember(all) { all.flatMapTo(sortedSetOf<QuoteColor>()) { group -> group.quotes.map { it.color } }.toList() }
    // The last quote of the chosen color may have been deleted.
    val color = chosen?.takeIf { it in colors }
    val groups = remember(all, color) { all.only(color) }
    Column(Modifier.fillMaxSize().padding(start = contentPadding.calculateStartPadding(direction), top = contentPadding.calculateTopPadding(), end = contentPadding.calculateEndPadding(direction))) {
        val count = groups.sumOf { it.quotes.size }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) MenuButton(R.drawable.ic_back, R.string.back, onBack)
            ScreenHeader(stringResource(R.string.quotes), Modifier.padding(start = if (onBack == null) 20.dp else 0.dp), if (count > 0) count.toString() else null)
        }
        if (groups.isEmpty()) Text(stringResource(R.string.no_quotes), Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (colors.size > 1) QuoteColors(colors, color, onChoose = { chosen = if (it == color) null else it }, Modifier.padding(horizontal = 8.dp))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 24.dp)) {
            groups.forEachIndexed { i, group ->
                item(key = "book ${group.book.id}") { BookHeader(group, first = i == 0) }
                items(group.quotes, key = { it.id }) { quote ->
                    QuoteRow(quote, onChoose = if (group.here) ({ onOpen(group.book.id, quote.startOffset) }) else null, onRemove = { onRemove(quote.id) }) { PlaceAndTime(group.book, quote) }
                }
            }
        }
    }
}

@Composable
private fun BookHeader(group: BookQuotes, first: Boolean) {
    val context = LocalContext.current
    val noteLabel = stringResource(R.string.note)
    Column {
        if (!first) HorizontalDivider(Modifier.padding(top = 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 20.dp, top = 12.dp, bottom = 4.dp)) {
                Text(group.book.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                group.book.authors?.let { Text(it, color = muted, style = MaterialTheme.typography.bodySmall) }
                if (!group.here) Text(stringResource(R.string.quotes_book_gone), color = muted, style = MaterialTheme.typography.bodySmall)
            }
            MenuButton(R.drawable.ic_share, R.string.quotes_share, { share(context, quotesAsText(group, noteLabel)) })
        }
    }
}

@Composable
private fun PlaceAndTime(book: LibraryBook, quote: QuoteEntity) {
    Row {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        val style = MaterialTheme.typography.labelMedium
        Text(dateAndTime(quote.createdAt), Modifier.weight(1f), color = muted, style = style)
        book.length?.takeIf { it > 0 }?.let { Text(stringResource(R.string.percent, percentOf(quote.startOffset, it)), color = muted, style = style) }
    }
}
