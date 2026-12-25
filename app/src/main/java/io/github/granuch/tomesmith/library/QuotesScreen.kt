package io.github.granuch.tomesmith.library

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import io.github.granuch.tomesmith.ui.label
import io.github.granuch.tomesmith.ui.shareFile
import kotlinx.coroutines.launch

/** Quotes under the names of their books. [onBack] is null when this is a tab and not the page of one book. */
@Composable
fun QuotesScreen(all: List<BookQuotes>, onOpen: (bookId: Long, offset: Int) -> Unit, onRemove: (Long) -> Unit, onBack: (() -> Unit)?, contentPadding: PaddingValues) {
    val direction = LocalLayoutDirection.current
    var chosen by rememberSaveable { mutableStateOf<QuoteColor?>(null) }
    val colors = remember(all) { all.flatMapTo(sortedSetOf<QuoteColor>()) { group -> group.quotes.map { it.color } }.toList() }
    // The last quote of the chosen color may have been deleted.
    val color = chosen?.takeIf { it in colors }
    val words = rememberTextFieldState()
    var searching by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = searching) { searching = false }
    val query = if (searching) words.text.toString() else ""
    val groups = remember(all, color, query) { all.only(color, query) }
    Column(Modifier.fillMaxSize().padding(start = contentPadding.calculateStartPadding(direction), top = contentPadding.calculateTopPadding(), end = contentPadding.calculateEndPadding(direction))) {
        val count = groups.sumOf { it.quotes.size }
        if (searching) SearchRow(words, stringResource(R.string.quotes_search), onClose = { searching = false }) else Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) MenuButton(R.drawable.ic_back, R.string.back, onBack)
            ScreenHeader(stringResource(R.string.quotes), Modifier.weight(1f).padding(start = if (onBack == null) 20.dp else 0.dp), if (count > 0) count.toString() else null)
            // On the page of one book its own button does the same.
            if (groups.size > 1) ExportButton(groups, title = null)
            if (all.isNotEmpty()) MenuButton(R.drawable.ic_search, R.string.quotes_search, { searching = true })
        }
        if (colors.size > 1) QuoteColors(colors, color, onChoose = { chosen = if (it == color) null else it }, Modifier.padding(horizontal = 8.dp))
        if (groups.isEmpty()) Text(stringResource(if (all.isEmpty()) R.string.no_quotes else R.string.search_nothing), Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 24.dp)) {
            groups.forEachIndexed { i, group ->
                item(key = "book ${group.book.id}") { BookHeader(group, first = i == 0) }
                items(group.quotes, key = { it.id }) { quote ->
                    QuoteRow(quote, onChoose = if (group.here) ({ onOpen(group.book.id, quote.startOffset) }) else null, onRemove = { onRemove(quote.id) }, whole = query.isNotBlank()) { PlaceAndTime(group.book, quote) }
                }
            }
        }
    }
}

@Composable
private fun BookHeader(group: BookQuotes, first: Boolean) {
    Column {
        if (!first) HorizontalDivider(Modifier.padding(top = 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 20.dp, top = 12.dp, bottom = 4.dp)) {
                Text(group.book.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                group.book.authors?.let { Text(it, color = muted, style = MaterialTheme.typography.bodySmall) }
                if (!group.here) Text(stringResource(R.string.quotes_book_gone), color = muted, style = MaterialTheme.typography.bodySmall)
            }
            ExportButton(listOf(group), group.book.title)
        }
    }
}

/** Hands the quotes of [groups] to another app or saves them. [title] is null for several books. */
@Composable
private fun ExportButton(groups: List<BookQuotes>, title: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val words = ExportWords(stringResource(R.string.note), QuoteColor.entries.associateWith { stringResource(it.label) }, stringResource(R.string.language))
    var choosing by remember { mutableStateOf(false) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MARKDOWN)) { target ->
        if (target != null) scope.launch {
            val saved = writeExport(context, target, quotesAsMarkdown(groups, words))
            Toast.makeText(context, if (saved) R.string.quotes_saved else R.string.quotes_not_saved, Toast.LENGTH_LONG).show()
        }
    }
    Box {
        MenuButton(R.drawable.ic_share, if (title == null) R.string.quotes_share_all else R.string.quotes_share, { choosing = true })
        DropdownMenu(choosing, onDismissRequest = { choosing = false }) {
            @Composable
            fun Choice(@StringRes name: Int, action: () -> Unit) = DropdownMenuItem(text = { Text(stringResource(name)) }, onClick = { choosing = false; action() })
            Choice(R.string.quotes_as_text) { share(context, groups.joinToString("\n\n\n") { quotesAsText(it, words.note) }) }
            Choice(R.string.quotes_as_file) { scope.launch { shareFile(context, R.string.quotes_not_shared) { exportFile(it, title, quotesAsMarkdown(groups, words)) } } }
            Choice(R.string.quotes_save) { saver.launch(exportName(title)) }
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
