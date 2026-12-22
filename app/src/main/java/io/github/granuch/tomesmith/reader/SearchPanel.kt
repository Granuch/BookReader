package io.github.granuch.tomesmith.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.book.BookContent
import io.github.granuch.tomesmith.book.SearchResult
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.SearchField

/** Everything that was found, over the whole page. [result] is null while the search is running. */
@Composable
internal fun SearchPanel(
    words: TextFieldState,
    result: SearchResult?,
    selected: Int,
    content: BookContent,
    onChoose: (Int) -> Unit,
    onClose: () -> Unit,
) {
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
            val focus = remember { FocusRequester() }
            SearchField(words, focus, stringResource(R.string.search), Modifier.weight(1f))
            if (words.text.isNotEmpty()) {
                MenuButton(R.drawable.ic_close, R.string.search_clear, {
                    words.clearText()
                    focus.requestFocus()
                })
            }
        }
        HorizontalDivider()
        if (words.text.isBlank() || result == null) return@Column
        Text(
            text = when {
                result.hits.isEmpty() -> stringResource(R.string.search_nothing)
                !result.complete -> stringResource(R.string.search_too_many, result.hits.size)
                else -> pluralStringResource(R.plurals.search_found, result.hits.size, result.hits.size)
            },
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Coming back to the list shows the place that was open.
        val list = rememberLazyListState(initialFirstVisibleItemIndex = (selected - 1).coerceIn(0, maxOf(0, result.hits.lastIndex)))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = list,
            // The insets include the keyboard.
            contentPadding = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues(),
        ) {
            itemsIndexed(result.hits) { i, hit ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (i == selected) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.background)
                        .selectable(i == selected, onClick = { onChoose(i) })
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val accent = MaterialTheme.colorScheme.primary
                    Text(
                        text = buildAnnotatedString {
                            append(hit.before)
                            withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold)) { append(hit.match) }
                            append(hit.after)
                        },
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        val muted = MaterialTheme.colorScheme.onSurfaceVariant
                        Text(
                            text = content.chapters.getOrNull(chapterAt(content.chapters, hit.start))?.title.orEmpty(),
                            modifier = Modifier.weight(1f),
                            color = muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(stringResource(R.string.percent, percentOf(hit.start, content.length)), color = muted, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

/** Takes the place of the progress line while the found places are looked through. */
@Composable
internal fun FoundBar(selected: Int, count: Int, onList: () -> Unit, onSelect: (Int) -> Unit, onClose: () -> Unit, modifier: Modifier) {
    Row(modifier.background(MaterialTheme.colorScheme.surfaceContainer), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier.weight(1f).fillMaxHeight().clickable(onClick = onList, role = Role.Button).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.search_position, selected + 1, count), style = MaterialTheme.typography.labelLarge)
        }
        MenuButton(R.drawable.ic_previous, R.string.search_previous, { onSelect(selected - 1) }, enabled = selected > 0)
        MenuButton(R.drawable.ic_next, R.string.search_next, { onSelect(selected + 1) }, enabled = selected < count - 1)
        MenuButton(R.drawable.ic_close, R.string.close, onClose)
    }
}
