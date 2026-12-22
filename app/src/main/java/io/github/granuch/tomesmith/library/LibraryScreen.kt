package io.github.granuch.tomesmith.library

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.BrokenFile
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.folderName
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.BookCover
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.message
import java.io.File
import kotlinx.coroutines.delay

private val Side = 20.dp

@Composable
fun LibraryScreen(
    state: LibraryState,
    backupFailed: Boolean,
    coverFile: (String) -> File,
    onOpen: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    onChooseFolder: () -> Unit,
    onRefresh: () -> Unit,
    onBackUp: () -> Unit,
    contentPadding: PaddingValues,
) {
    if (state.folder == null && state.bookCount == 0) {
        Message(stringResource(R.string.choose_folder_title), stringResource(R.string.choose_folder_text), contentPadding) {
            ActionButton(stringResource(R.string.choose_folder), onChooseFolder)
        }
        return
    }
    var removing by rememberSaveable { mutableStateOf<Long?>(null) }
    (state.others + listOfNotNull(state.current)).find { it.id == removing }?.let { book ->
        RemoveDialog(book, onRemove = { onRemove(book.id); removing = null }, onClose = { removing = null })
    }
    // Only a copy of our own can be removed: files in the folder belong to the user.
    val onHold = { book: LibraryBook -> if (book.own) removing = book.id }
    val direction = LocalLayoutDirection.current
    val start = contentPadding.calculateStartPadding(direction) + Side
    // The page block of the last cover already leaves some space on the right.
    val end = contentPadding.calculateEndPadding(direction) + Side - 8.dp
    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        ScreenHeader(stringResource(R.string.tab_library), Modifier.padding(start = start, end = end), headerNote(state))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 100.dp),
            contentPadding = PaddingValues(start = start, end = end, bottom = contentPadding.calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Always one item: a list keeps its place by the first visible item, so a notice added as
            // an item of its own would appear above the edge of the screen.
            item(key = "top", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (backupFailed) Notice(stringResource(R.string.backup_failed_notice), stringResource(R.string.try_again), onBackUp)
                    Top(state, coverFile, onOpen, onHold, onChooseFolder, onRefresh)
                }
            }
            items(state.others, key = { it.id }, contentType = { "book" }) { BookCell(it, coverFile, state.scan, onOpen, onHold) }
        }
    }
}

/** Everything above the grid: problems, the book being read, or an explanation why there are no books. */
@Composable
private fun Top(
    state: LibraryState,
    coverFile: (String) -> File,
    onOpen: (Long) -> Unit,
    onHold: (LibraryBook) -> Unit,
    onChooseFolder: () -> Unit,
    onRefresh: () -> Unit,
) {
    val folder = state.folder?.let(::folderName).orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // After a restore the books are known, but not where their files are.
        if (state.folder == null) Notice(stringResource(R.string.folder_missing), stringResource(R.string.choose_folder), onChooseFolder)
        when (state.scan) {
            ScanState.NO_ACCESS -> Notice(stringResource(R.string.folder_lost, folder), stringResource(R.string.choose_folder), onChooseFolder)
            ScanState.FAILED -> Notice(stringResource(R.string.folder_failed, folder), stringResource(R.string.try_again), onRefresh)
            ScanState.IDLE, ScanState.RUNNING -> Unit
        }
        if (state.broken.isNotEmpty()) BrokenFiles(state.broken)
        if (state.current != null) CurrentBook(state.current, coverFile, state.scan, onOpen, onHold)
        if (state.bookCount == 0 && state.scan == ScanState.IDLE) {
            Column {
                Text(stringResource(R.string.no_books_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.no_books_text, folder), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RemoveDialog(book: LibraryBook, onRemove: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onRemove) { Text(stringResource(R.string.remove)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        title = { Text(book.title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(stringResource(R.string.remove_text)) },
    )
}

/** Shown while a book from another app is being added, and when that fails. */
@Composable
fun ImportDialog(state: ImportState, onClose: () -> Unit) {
    when (state) {
        ImportState.Idle, is ImportState.Done -> Unit
        ImportState.Working -> {
            // Most books are ready before anybody could read a message.
            var slow by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(500)
                slow = true
            }
            if (slow) AlertDialog(onDismissRequest = {}, confirmButton = {}, text = { Text(stringResource(R.string.please_wait)) })
        }
        is ImportState.Failed -> AlertDialog(
            onDismissRequest = onClose,
            confirmButton = { TextButton(onClose) { Text(stringResource(R.string.close)) } },
            title = { Text(stringResource(R.string.open_failed), style = MaterialTheme.typography.titleLarge) },
            text = { Text(stringResource(state.error?.message ?: R.string.import_failed)) },
        )
    }
}

/** The number of books, or a sign that the folder is being read when that takes a noticeable time. */
@Composable
private fun headerNote(state: LibraryState): String? {
    val running = state.scan == ScanState.RUNNING
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        if (running) delay(500)
        slow = running
    }
    return when {
        slow && running -> stringResource(R.string.reading_folder)
        state.bookCount == 0 -> null
        else -> pluralStringResource(R.plurals.book_count, state.bookCount, state.bookCount)
    }
}

@Composable
private fun CurrentBook(book: LibraryBook, coverFile: (String) -> File, scan: ScanState, onOpen: (Long) -> Unit, onHold: (LibraryBook) -> Unit) {
    Column {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Cover(book, coverFile, scan, Modifier.width(126.dp).combinedClickable(onLongClick = { onHold(book) }, onClick = { onOpen(book.id) }))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(book.title, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                Authors(book)
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.percent_read, book.percent), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f).heightIn(min = 10.dp))
                ActionButton(stringResource(R.string.continue_reading), { onOpen(book.id) }, Modifier.fillMaxWidth().padding(end = 8.dp))
            }
        }
        Spacer(Modifier.height(20.dp))
        HorizontalDivider()
    }
}

@Composable
private fun BookCell(book: LibraryBook, coverFile: (String) -> File, scan: ScanState, onOpen: (Long) -> Unit, onHold: (LibraryBook) -> Unit) {
    Column(Modifier.combinedClickable(onLongClick = { onHold(book) }, onClick = { onOpen(book.id) })) {
        Cover(book, coverFile, scan)
        Spacer(Modifier.height(7.dp))
        Column(Modifier.padding(end = 6.dp)) {
            Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Authors(book)
        }
    }
}

/** A scan may have extracted a missing cover, so its end is a reason to try again. */
@Composable
private fun Cover(book: LibraryBook, coverFile: (String) -> File, scan: ScanState, modifier: Modifier = Modifier) =
    BookCover(book.coverFile?.let(coverFile), book.title, book.authors, book.id, book.progress, book.length, modifier, attempt = scan)

@Composable
private fun Authors(book: LibraryBook) {
    if (book.authors == null) return
    Text(
        text = book.authors,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        overflow = TextOverflow.Ellipsis,
        maxLines = 1,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun Notice(text: String, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.small).padding(start = 14.dp, top = 12.dp, end = 14.dp)) {
        Text(text)
        TextButton(onAction, contentPadding = PaddingValues(0.dp)) { Text(action) }
    }
}

@Composable
private fun BrokenFiles(files: List<BrokenFile>) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = pluralStringResource(R.plurals.broken_files, files.size, files.size),
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { open = !open }) { Text(stringResource(if (open) R.string.hide else R.string.show)) }
        }
        if (open) {
            for (file in files) {
                Column(Modifier.padding(bottom = 12.dp)) {
                    Text(if (file.path.isEmpty()) file.name else "${file.path}/${file.name}")
                    Text(stringResource(file.error.message), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun Message(title: String, text: String, contentPadding: PaddingValues, action: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding).padding(horizontal = Side, vertical = 48.dp).widthIn(max = 480.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        action()
    }
}
