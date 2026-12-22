package io.github.granuch.tomesmith.library

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.settings.BookOrder
import io.github.granuch.tomesmith.settings.LibraryGroup
import io.github.granuch.tomesmith.settings.LibraryView
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.SearchField
import java.io.File

@Composable
internal fun LibraryButtons(view: LibraryView, onSearch: () -> Unit, onNewShelf: () -> Unit, onView: ((LibraryView) -> LibraryView) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    Row {
        MenuButton(R.drawable.ic_search, R.string.library_search, onSearch)
        if (view.group == LibraryGroup.SHELVES) MenuButton(R.drawable.ic_plus, R.string.shelf_new, onNewShelf)
        // Authors, series and genres have an order of their own.
        if (view.group == LibraryGroup.ALL || view.group == LibraryGroup.STATUS || view.group == LibraryGroup.SHELVES) {
            Box {
                MenuButton(R.drawable.ic_sort, R.string.library_order, { choosing = true })
                DropdownMenu(choosing, onDismissRequest = { choosing = false }) {
                    for (order in BookOrder.entries) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(order.label),
                                    color = if (order == view.order) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (order == view.order) FontWeight.Bold else null,
                                )
                            },
                            onClick = {
                                choosing = false
                                onView { it.copy(order = order) }
                            },
                        )
                    }
                }
            }
        }
        if (view.list) {
            MenuButton(R.drawable.ic_grid, R.string.library_as_covers, { onView { it.copy(list = false) } })
        } else {
            MenuButton(R.drawable.ic_list, R.string.library_as_list, { onView { it.copy(list = true) } })
        }
    }
}

@Composable
internal fun SearchRow(words: TextFieldState, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        MenuButton(R.drawable.ic_back, R.string.close, onClose)
        SearchField(words, focus, stringResource(R.string.library_search), Modifier.weight(1f))
        if (words.text.isNotEmpty()) {
            MenuButton(R.drawable.ic_close, R.string.search_clear, {
                words.clearText()
                focus.requestFocus()
            })
        }
    }
}

@Composable
internal fun Groups(current: LibraryGroup, onChoose: (LibraryGroup) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp).selectableGroup()) {
            for (group in LibraryGroup.entries) {
                val selected = group == current
                val line = MaterialTheme.colorScheme.primary
                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .selectable(selected, role = Role.Tab, onClick = { onChoose(group) })
                        .drawBehind { if (selected) drawRect(line, Offset(12.dp.toPx(), size.height - 3.dp.toPx()), Size(size.width - 24.dp.toPx(), 3.dp.toPx())) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(group.label),
                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.Bold else null,
                    )
                }
            }
        }
        HorizontalDivider()
    }
}

@Composable
internal fun SectionHeader(section: Section, group: LibraryGroup, onShelf: (Long) -> Unit) {
    val name = section.name ?: stringResource(
        when {
            section.status != null -> section.status.label
            group == LibraryGroup.SERIES -> R.string.series_none
            group == LibraryGroup.GENRES -> R.string.genre_none
            group == LibraryGroup.SHELVES -> R.string.shelf_none
            else -> R.string.author_unknown
        },
    )
    if (section.shelf == null) {
        SectionName(name, Modifier.padding(top = 10.dp))
        return
    }
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionName(name, Modifier.weight(1f))
            TextButton({ onShelf(section.shelf) }, contentPadding = PaddingValues(start = 16.dp)) { Text(stringResource(R.string.shelf_change)) }
        }
        if (section.books.isEmpty()) Text(stringResource(R.string.shelf_empty), Modifier.padding(bottom = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SectionName(name: String, modifier: Modifier) =
    Text(name, modifier.semantics { heading() }, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)

/** One book as a line. What the heading above already says is left out. */
@Composable
internal fun BookLine(book: LibraryBook, group: LibraryGroup, coverFile: (String) -> File, scan: ScanState, onOpen: (Long) -> Unit, onHold: (Long) -> Unit) {
    Column(Modifier.bookClicks(book.id, onOpen, onHold)) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(book, coverFile, scan, Modifier.width(54.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                if (group != LibraryGroup.AUTHORS) Authors(book)
                if (group != LibraryGroup.SERIES && book.series != null) {
                    Text(
                        text = seriesLine(book.series, book.seriesNumber),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            if (book.status == BookStatus.READING) {
                Text(stringResource(R.string.percent, book.percent), fontWeight = FontWeight.Bold)
            } else if (group != LibraryGroup.STATUS) {
                Text(stringResource(book.status.label), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        HorizontalDivider()
    }
}

/** A tap opens the book, and a long press the page about it. */
@Composable
internal fun Modifier.bookClicks(id: Long, onOpen: (Long) -> Unit, onHold: (Long) -> Unit): Modifier =
    combinedClickable(onLongClickLabel = stringResource(R.string.book_about), onLongClick = { onHold(id) }, onClick = { onOpen(id) })

@Composable
internal fun seriesLine(name: String, number: Double?): String = number?.let { stringResource(R.string.series_number, name, seriesNumber(it)) } ?: name

internal fun seriesNumber(number: Double): String = if (number % 1.0 == 0.0) number.toLong().toString() else number.toString()

/** The letters at the side. A finger may slide over them. */
@Composable
internal fun LetterIndex(letters: List<String>, modifier: Modifier, onChoose: (Int) -> Unit) {
    val choose by rememberUpdatedState(onChoose)
    Column(
        modifier
            .width(32.dp)
            .pointerInput(letters) {
                awaitEachGesture {
                    fun letterAt(y: Float) = (y / size.height * letters.size).toInt().coerceIn(letters.indices)
                    val down = awaitFirstDown()
                    down.consume()
                    var last = letterAt(down.position.y)
                    choose(last)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        val now = letterAt(change.position.y)
                        if (now != last) choose(now)
                        last = now
                    }
                }
            }
            // The headings themselves lead a screen reader through the list.
            .clearAndSetSemantics { },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for (letter in letters) Text(letter, Modifier.padding(vertical = 2.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
    }
}

private val LibraryGroup.label: Int
    get() = when (this) {
        LibraryGroup.ALL -> R.string.group_all
        LibraryGroup.AUTHORS -> R.string.group_authors
        LibraryGroup.SERIES -> R.string.group_series
        LibraryGroup.SHELVES -> R.string.group_shelves
        LibraryGroup.GENRES -> R.string.group_genres
        LibraryGroup.STATUS -> R.string.group_status
    }

private val BookOrder.label: Int
    get() = when (this) {
        BookOrder.RECENT -> R.string.order_recent
        BookOrder.ADDED -> R.string.order_added
        BookOrder.TITLE -> R.string.order_title
        BookOrder.AUTHOR -> R.string.order_author
    }

internal val BookStatus.label: Int
    get() = when (this) {
        BookStatus.PLANNED -> R.string.status_planned
        BookStatus.READING -> R.string.status_reading
        BookStatus.FINISHED -> R.string.finished
        BookStatus.DROPPED -> R.string.status_dropped
    }
