package io.github.granuch.tomesmith.reader

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.book.BookContent
import io.github.granuch.tomesmith.book.Chapter
import io.github.granuch.tomesmith.data.BookmarkEntity
import io.github.granuch.tomesmith.data.QuoteEntity
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.TextTabs

/** The parts of the panel, in the order of their tabs. */
internal enum class ContentsTab(@get:StringRes val label: Int) { CHAPTERS(R.string.contents), BOOKMARKS(R.string.bookmarks), QUOTES(R.string.quotes) }

/** Every place that can be reached by its name, over the whole page: the chapters and what the user has marked. */
@Composable
internal fun ContentsPanel(
    first: ContentsTab,
    book: OpenBook,
    offset: Int,
    notes: BookNotes,
    actions: NoteActions,
    onChoose: (Int) -> Unit,
    onClose: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(first) }
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Nothing may reach the page underneath.
            .clickable(interactionSource = null, indication = null, onClick = {})
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_back, R.string.close, onClose)
            Text(book.title, Modifier.padding(end = 20.dp).semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        }
        TextTabs(ContentsTab.entries.map { stringResource(it.label) }, tab.ordinal) { tab = ContentsTab.entries[it] }
        when (tab) {
            ContentsTab.CHAPTERS -> Chapters(book.content.chapters, offset, book.content.length, onChoose)
            ContentsTab.BOOKMARKS -> Bookmarks(book, notes.bookmarks, onChoose, actions::removeBookmark)
            ContentsTab.QUOTES -> Quotes(book, notes.quotes, onChoose, actions::removeQuote)
        }
    }
}

/** Opens at the chapter that is being read. */
@Composable
private fun Chapters(chapters: List<Chapter>, offset: Int, length: Int, onChoose: (Int) -> Unit) {
    val current = chapterAt(chapters, offset)
    val top = remember(chapters) { chapters.minOfOrNull { it.depth } ?: 0 }
    if (chapters.isEmpty()) return Nothing(R.string.no_contents)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        // A few chapters above the current one show where it is.
        state = rememberLazyListState(initialFirstVisibleItemIndex = (current - 3).coerceAtLeast(0)),
        contentPadding = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues(),
    ) {
        itemsIndexed(chapters) { i, chapter ->
            val selected = i == current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(selected, onClick = { onChoose(chapter.start.coerceAtMost(length - 1)) })
                    .heightIn(min = 48.dp)
                    // Very deep levels would leave no room for the words.
                    .padding(start = (20 + 18 * (chapter.depth - top).coerceAtMost(4)).dp, top = 8.dp, end = 20.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = chapter.title,
                    modifier = Modifier.weight(1f),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (selected) FontWeight.Bold else null,
                )
                Text(
                    text = stringResource(R.string.percent, percentOf(chapter.start, length)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

/** Says why a list is empty. */
@Composable
private fun Nothing(@StringRes text: Int) {
    Text(stringResource(text), Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Bookmarks(book: OpenBook, bookmarks: List<BookmarkEntity>, onChoose: (Int) -> Unit, onRemove: (Long) -> Unit) {
    if (bookmarks.isEmpty()) return Nothing(R.string.no_bookmarks)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues()) {
        items(bookmarks, key = { it.id }) { bookmark ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f).clickable { onChoose(bookmark.charOffset) }.heightIn(min = 56.dp).padding(start = 20.dp, top = 10.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                ) {
                    val text = if (book.pdf != null) stringResource(R.string.page_number, bookmark.charOffset + 1) else bookmark.excerpt
                    Text(text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    PlaceLine(book.content, bookmark.charOffset)
                }
                MenuButton(R.drawable.ic_close, R.string.bookmark_remove, { onRemove(bookmark.id) })
            }
        }
    }
}

@Composable
private fun Quotes(book: OpenBook, quotes: List<QuoteEntity>, onChoose: (Int) -> Unit, onRemove: (Long) -> Unit) {
    if (quotes.isEmpty()) return Nothing(if (book.pdf == null) R.string.no_quotes else R.string.no_quotes_pdf)
    var asking by rememberSaveable { mutableStateOf<Long?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues()) {
        items(quotes, key = { it.id }) { quote ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f).clickable { onChoose(quote.startOffset) }.padding(start = 20.dp, top = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Quoted(quote.text, maxLines = 6)
                    quote.note?.let { Text(it, maxLines = 6, overflow = TextOverflow.Ellipsis) }
                    PlaceLine(book.content, quote.startOffset)
                }
                MenuButton(R.drawable.ic_close, R.string.quote_delete, { if (quote.note == null) onRemove(quote.id) else asking = quote.id })
            }
        }
    }
    asking?.let { id -> DeleteQuoteDialog(onDelete = { onRemove(id) }, onClose = { asking = null }) }
}

/** The chapter and the percentage of a place, in quiet letters. */
@Composable
internal fun PlaceLine(content: BookContent, offset: Int) {
    val chapters = content.chapters
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        val style = MaterialTheme.typography.labelMedium
        Text(chapters.getOrNull(chapterAt(chapters, offset))?.title.orEmpty(), Modifier.weight(1f), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
        Text(stringResource(R.string.percent, percentOf(offset, content.length)), color = muted, style = style)
    }
}
