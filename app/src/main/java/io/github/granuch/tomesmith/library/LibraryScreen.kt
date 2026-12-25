package io.github.granuch.tomesmith.library

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.BrokenFile
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.folderName
import io.github.granuch.tomesmith.settings.LibraryGroup
import io.github.granuch.tomesmith.settings.LibraryView
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.BookCover
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.TextTabs
import io.github.granuch.tomesmith.ui.message
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Side = 20.dp

@Composable
fun LibraryScreen(
    state: LibraryState,
    /** Why the last backup is not complete, or null when it is. */
    @StringRes backupProblem: Int?,
    coverFile: (String) -> File,
    onOpen: (Long) -> Unit,
    onAbout: (Long) -> Unit,
    /** Null makes a new shelf. */
    onShelf: (Long?) -> Unit,
    onSeries: (String) -> Unit,
    onVersions: () -> Unit,
    onSearchBooks: (String) -> Unit,
    onView: ((LibraryView) -> LibraryView) -> Unit,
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
    val words = rememberTextFieldState()
    var searching by rememberSaveable { mutableStateOf(false) }
    val query = if (searching) words.text.toString() else ""
    BackHandler(enabled = searching) { searching = false }
    val view = state.view
    val genreLines = stringArrayResource(R.array.genres)
    val genres = remember(genreLines) { GenreNames(genreLines.asList()) }
    val sections = remember(state, query, genres) { state.sections(query, genres) }
    val letters = remember(sections, view.group) { if (view.group == LibraryGroup.AUTHORS && sections.size >= 8) letters(sections) else emptyList() }
    val showCurrent = view.group == LibraryGroup.ALL && query.isBlank() && state.current != null
    val direction = LocalLayoutDirection.current
    val start = contentPadding.calculateStartPadding(direction) + Side
    // The page block of the last cover already leaves some space on the right.
    val end = contentPadding.calculateEndPadding(direction) + (if (view.list) Side else Side - 8.dp) + if (letters.isEmpty()) 0.dp else 14.dp
    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        if (searching) {
            SearchRow(words, stringResource(R.string.library_search), onClose = { searching = false })
        } else {
            Row(Modifier.padding(start = start, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                ScreenHeader(stringResource(R.string.tab_library), Modifier.weight(1f), headerNote(state))
                if (state.bookCount > 0) LibraryButtons(view, onSearch = { searching = true }, onNewShelf = { onShelf(null) }, onView)
            }
        }
        if (state.bookCount > 0) TextTabs(LibraryGroup.entries.map { stringResource(it.label) }, view.group.ordinal) { i -> onView { it.copy(group = LibraryGroup.entries[i]) } }
        Box(Modifier.weight(1f)) {
            // Another arrangement begins at its top.
            key(view) {
                val grid = rememberLazyGridState()
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = if (view.list) 340.dp else 100.dp),
                    modifier = Modifier.fillMaxSize(),
                    state = grid,
                    contentPadding = PaddingValues(start = start, top = if (showCurrent) 16.dp else if (view.list) 6.dp else 0.dp, end = end, bottom = contentPadding.calculateBottomPadding() + 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (view.list) 20.dp else 6.dp),
                    verticalArrangement = Arrangement.spacedBy(if (view.list) 0.dp else 18.dp),
                ) {
                    // Always one item: a list keeps its place by the first visible item, so a notice added as
                    // an item of its own would appear above the edge of the screen.
                    item(key = "top", span = { GridItemSpan(maxLineSpan) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (backupProblem != null) Notice(stringResource(backupProblem), stringResource(R.string.try_again), onBackUp)
                            if (state.oldVersions > 0) Notice(pluralStringResource(R.plurals.versions_found, state.oldVersions, state.oldVersions), stringResource(R.string.versions_look), onVersions)
                            Top(state, showCurrent, coverFile, onOpen, onAbout, onChooseFolder, onRefresh)
                            if (query.isNotBlank()) {
                                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onSearchBooks(query) }.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                    Icon(painterResource(R.drawable.ic_search), null, Modifier.size(22.dp), MaterialTheme.colorScheme.primary)
                                    Text(stringResource(R.string.search_books_for, query.trim()), color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            if (query.isNotBlank() && sections.isEmpty()) Text(stringResource(R.string.library_nothing), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (query.isBlank() && view.group == LibraryGroup.FAVORITES && sections.isEmpty()) Text(stringResource(R.string.favorites_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    for (section in sections) {
                        if (view.group != LibraryGroup.ALL && view.group != LibraryGroup.FAVORITES) item(key = section.key, span = { GridItemSpan(maxLineSpan) }, contentType = "section") { SectionHeader(section, view.group, onShelf, onSeries) }
                        // With several genres or shelves one book is on the screen several times.
                        items(section.books, key = { "${it.id} ${section.key}" }, contentType = { "book" }) {
                            if (view.list) BookLine(it, view.group, coverFile, state.scan, onOpen, onAbout) else BookCell(it, coverFile, state.scan, onOpen, onAbout)
                        }
                    }
                }
                if (letters.isNotEmpty()) {
                    val scope = rememberCoroutineScope()
                    LetterIndex(letters.map { it.first }, Modifier.align(Alignment.CenterEnd).padding(end = contentPadding.calculateEndPadding(direction), bottom = contentPadding.calculateBottomPadding())) { chosen ->
                        val section = letters[chosen].second
                        // The item on top, and for every section before it the heading with its books.
                        scope.launch { grid.scrollToItem(1 + sections.take(section).sumOf { it.books.size + 1 }) }
                    }
                }
            }
        }
    }
}

/** Everything above the grid: problems, the book being read, or an explanation why there are no books. */
@Composable
private fun Top(
    state: LibraryState,
    showCurrent: Boolean,
    coverFile: (String) -> File,
    onOpen: (Long) -> Unit,
    onHold: (Long) -> Unit,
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
        if (showCurrent && state.current != null) CurrentBook(state.current, state.finished, coverFile, state.scan, onOpen, onHold)
        if (state.bookCount == 0 && state.scan == ScanState.IDLE) {
            Column {
                Text(stringResource(R.string.no_books_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.no_books_text, folder), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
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
private fun CurrentBook(book: LibraryBook, finished: EndOfBook?, coverFile: (String) -> File, scan: ScanState, onOpen: (Long) -> Unit, onHold: (Long) -> Unit) {
    Column {
        BookHead(book, coverFile, scan, onOpen, Modifier.bookClicks(book.id, onOpen, onHold)) {
            if (finished == null) return@BookHead
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            book.series?.let { Text(seriesLine(it, book.seriesNumber), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) }
            Text(stringResource(R.string.next_after, finished.book.title), Modifier.padding(top = 10.dp), color = muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
            finished.next?.skipped?.let { Text(skippedVolumes(it), color = muted, style = MaterialTheme.typography.bodySmall) }
        }
        Spacer(Modifier.height(20.dp))
        HorizontalDivider()
    }
}

/** A large cover with the main facts and the button that opens the book. */
@Composable
internal fun BookHead(
    book: LibraryBook,
    coverFile: (String) -> File,
    scan: ScanState,
    onOpen: (Long) -> Unit,
    coverModifier: Modifier = Modifier,
    titleLines: Int = 4,
    details: @Composable () -> Unit = {},
) {
    Row(Modifier.height(IntrinsicSize.Min)) {
        Cover(book, coverFile, scan, Modifier.width(126.dp).then(coverModifier))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(book.title, maxLines = titleLines, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
            Authors(book, if (titleLines > 4) 6 else 1)
            details()
            Spacer(Modifier.height(14.dp))
            if (book.progress > 0f) Text(stringResource(R.string.percent_read, book.percent), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f).heightIn(min = 10.dp))
            val action = if (book.status == BookStatus.READING) R.string.continue_reading else R.string.read_book
            ActionButton(stringResource(action), { onOpen(book.id) }, Modifier.fillMaxWidth().padding(end = 8.dp))
        }
    }
}

@Composable
private fun BookCell(book: LibraryBook, coverFile: (String) -> File, scan: ScanState, onOpen: (Long) -> Unit, onHold: (Long) -> Unit) {
    Column(Modifier.bookClicks(book.id, onOpen, onHold)) {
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
internal fun Cover(book: LibraryBook, coverFile: (String) -> File, scan: ScanState, modifier: Modifier = Modifier) =
    BookCover(book.coverFile?.let(coverFile), book.title, book.authors, book.id, book.progress, book.thickness, modifier, attempt = scan)

@Composable
internal fun Authors(book: LibraryBook, lines: Int = 1) {
    if (book.authors == null) return
    Text(
        text = book.authors,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        overflow = TextOverflow.Ellipsis,
        maxLines = lines,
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
