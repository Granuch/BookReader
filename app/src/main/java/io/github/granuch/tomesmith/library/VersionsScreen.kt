package io.github.granuch.tomesmith.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.VersionFacts
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.CheckRow
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.dateAndTime
import java.io.File

/** Older versions of the books, all ticked at first. What is ticked will be deleted. */
@Composable
fun VersionsScreen(
    state: VersionsState,
    chosen: Set<Long>,
    working: Boolean,
    coverFile: (String) -> File,
    onChoose: (Set<Long>) -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
) {
    val count = state.groups.sumOf { group -> group.old.count { it.id in chosen } }
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_back, R.string.back_to_library, onBack)
            Text(stringResource(R.string.versions_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 20.dp)) {
            item(key = "about") { Text(stringResource(R.string.versions_about), Modifier.padding(bottom = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            for (group in state.groups) {
                item(key = "group ${group.newest.id}") { Newest(group.newest, state.books[group.newest.id], coverFile) }
                items(group.old, key = { it.id }) { old ->
                    CheckRow(old.id in chosen, { on -> onChoose(if (on) chosen + old.id else chosen - old.id) }) { Version(old, state.books[old.id], Modifier.weight(1f)) }
                }
                item(key = "end ${group.newest.id}") { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            }
        }
        ActionButton(
            text = if (count == 0) stringResource(R.string.versions_keep) else pluralStringResource(R.plurals.versions_delete, count, count),
            onClick = onDone,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            enabled = !working,
        )
    }
}

@Composable
private fun Newest(version: VersionFacts, book: LibraryBook?, coverFile: (String) -> File) {
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (book != null) Cover(book, coverFile, ScanState.IDLE, Modifier.width(54.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(book?.title ?: version.title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(2.dp))
            Text(stringResource(R.string.versions_newest, dateAndTime(version.modifiedAt)), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Read(book)
        }
    }
}

@Composable
private fun Version(version: VersionFacts, book: LibraryBook?, modifier: Modifier) {
    Column(modifier) {
        Text(dateAndTime(version.modifiedAt))
        Read(book)
    }
}

@Composable
private fun Read(book: LibraryBook?) {
    val text = when {
        book == null || book.status == BookStatus.PLANNED && book.progress == 0f -> return
        book.status == BookStatus.FINISHED -> stringResource(R.string.finished)
        else -> stringResource(R.string.percent_read, book.percent)
    }
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}
