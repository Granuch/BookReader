package io.github.granuch.tomesmith.reader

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.book.Chapter
import io.github.granuch.tomesmith.ui.MenuButton

/** The table of contents over the whole page. It opens at the chapter that is being read. */
@Composable
internal fun ContentsPanel(chapters: List<Chapter>, offset: Int, length: Int, onChoose: (Int) -> Unit, onClose: () -> Unit) {
    val current = chapterAt(chapters, offset)
    val top = remember(chapters) { chapters.minOfOrNull { it.depth } ?: 0 }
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
            Text(stringResource(R.string.contents), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        HorizontalDivider()
        if (chapters.isEmpty()) {
            Text(stringResource(R.string.no_contents), Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
}
