package io.github.granuch.tomesmith.catalog

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.book.BookClues
import io.github.granuch.tomesmith.book.folded
import io.github.granuch.tomesmith.book.isPlaceholder
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.MenuButton

/**
 * Looks a book up in the open catalogues, by its title, author and number or by words from its text. The user sees
 * and can change everything that is sent, and what is chosen only goes back into the form.
 */
@Composable
fun CatalogPanel(
    title: String,
    author: String,
    hasKey: Boolean,
    clues: BookClues?,
    kin: LibraryBook?,
    state: CatalogState,
    onLookInside: () -> Unit,
    onSearch: (title: String, author: String, isbn: String) -> Unit,
    onSearchText: (List<String>) -> Unit,
    onChoose: (CatalogBook) -> Unit,
    onKin: (LibraryBook) -> Unit,
    /** The words are right, although no catalogue has to know them. */
    onWords: (title: String, author: String) -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val titleWords = rememberTextFieldState(title)
    val authorWords = rememberTextFieldState(author)
    val isbn = rememberTextFieldState()
    val passages = listOf(rememberTextFieldState(), rememberTextFieldState())
    var byText by rememberSaveable { mutableStateOf(false) }
    var filled by rememberSaveable { mutableStateOf(false) }
    var usedPage by rememberSaveable { mutableStateOf(false) }
    var shownPassages by rememberSaveable { mutableIntStateOf(0) }
    val keyboard = LocalSoftwareKeyboardController.current

    fun usePage(page: BookClues) {
        titleWords.setTextAndPlaceCursorAtEnd(page.title.orEmpty())
        // A page without an author says nothing about the one that is known already.
        if (page.author != null) authorWords.setTextAndPlaceCursorAtEnd(page.author)
        usedPage = true
    }

    fun nextPassages(all: List<String>) {
        passages.forEachIndexed { i, field -> field.setTextAndPlaceCursorAtEnd(all[(shownPassages + i) % all.size]) }
        shownPassages += passages.size
    }

    LaunchedEffect(Unit) { onLookInside() }
    LaunchedEffect(clues) {
        if (clues == null || filled) return@LaunchedEffect
        filled = true
        if (clues.isbn != null) isbn.setTextAndPlaceCursorAtEnd(clues.isbn)
        // What the user has typed stays.
        if (titleWords.text.toString() == title && authorWords.text.toString() == author) {
            if (isPlaceholder(title)) {
                // Whoever has made such a file has often left their own name as the author. Both would find nothing.
                titleWords.clearText()
                authorWords.clearText()
            }
            // A book without an author has a title that nobody has checked.
            if (clues.title != null && authorWords.text.isEmpty()) usePage(clues)
        }
        if (clues.passages.isNotEmpty()) nextPassages(clues.passages)
    }
    val search = {
        keyboard?.hide()
        if (byText) onSearchText(passages.map { it.text.toString() }) else onSearch(titleWords.text.toString(), authorWords.text.toString(), isbn.text.toString())
    }
    val sent = if (byText) passages else listOf(titleWords, authorWords, isbn)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_back, R.string.back, onClose)
            Text(stringResource(R.string.catalog_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            item(key = "words") {
                Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (kin != null) {
                        Text(stringResource(R.string.kin_found, kin.title))
                        ActionButton(stringResource(R.string.kin_use), { onKin(kin) })
                        HorizontalDivider()
                    }
                    Text(stringResource(if (byText) R.string.catalog_about_text else if (hasKey) R.string.catalog_about_both else R.string.catalog_about), color = muted)
                    if (byText) {
                        for (field in passages) WordsField(field, R.string.catalog_words, search, lines = TextFieldLineLimits.MultiLine(1, 3))
                    } else {
                        WordsField(titleWords, R.string.field_title, search)
                        WordsField(authorWords, R.string.catalog_author, search)
                        if (clues?.isbn != null) WordsField(isbn, R.string.catalog_isbn, search)
                        FirstPage(clues, usedPage, titleWords.text.toString(), authorWords.text.toString(), ::usePage)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ActionButton(stringResource(R.string.catalog_search), search, enabled = state != CatalogState.Searching && sent.any { it.text.isNotBlank() })
                        if (byText && clues != null && clues.passages.size > passages.size) TextButton({ nextPassages(clues.passages) }) { Text(stringResource(R.string.catalog_other_words)) }
                    }
                    if (!byText && titleWords.text.isNotBlank() && (titleWords.text.toString() != title || authorWords.text.toString() != author)) {
                        TextButton({ onWords(titleWords.text.toString(), authorWords.text.toString()) }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.catalog_use_words)) }
                    }
                    if (byText || clues?.passages?.isNotEmpty() == true) {
                        if (hasKey) {
                            TextButton({ byText = !byText; onClear() }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(if (byText) R.string.catalog_by_title else R.string.catalog_by_text)) }
                        } else {
                            Text(stringResource(R.string.catalog_text_needs_key), color = muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    when (state) {
                        CatalogState.Idle -> Unit
                        CatalogState.Searching -> Text(stringResource(R.string.please_wait), color = muted)
                        is CatalogState.Found -> Outcome(state, byText)
                    }
                }
            }
            if (state is CatalogState.Found) items(state.books) { book ->
                HorizontalDivider()
                CatalogRow(book, state.covers[book.thumbnail]) { onChoose(book) }
            }
        }
    }
}

@Composable
private fun WordsField(state: TextFieldState, label: Int, onSearch: () -> Unit, lines: TextFieldLineLimits = TextFieldLineLimits.SingleLine) {
    OutlinedTextField(state, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) }, lineLimits = lines, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), onKeyboardAction = { onSearch() })
}

/** Says where the words come from, or offers those that the book has on its first page. */
@Composable
private fun FirstPage(clues: BookClues?, used: Boolean, title: String, author: String, onUse: (BookClues) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        clues == null -> Text(stringResource(R.string.catalog_reading), color = muted, style = MaterialTheme.typography.bodySmall)
        clues.title == null -> Unit
        folded(title) == folded(clues.title) && (clues.author == null || folded(author) == folded(clues.author)) -> if (used) Text(stringResource(R.string.catalog_from_page), color = muted, style = MaterialTheme.typography.bodySmall)
        else -> TextButton({ onUse(clues) }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.catalog_use_page, listOfNotNull(clues.title, clues.author).joinToString(", "))) }
    }
}

@Composable
private fun Outcome(state: CatalogState.Found, byText: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (state.keyRefused) Text(stringResource(R.string.catalog_key_refused))
    for (name in state.silent) if (!state.keyRefused || name != "Google Books") Text(stringResource(R.string.catalog_failed, name))
    // When nobody has answered, nobody can say that the book is unknown.
    if (state.books.isNotEmpty()) Text(stringResource(if (byText) R.string.catalog_choose_text else R.string.catalog_choose), color = muted)
    else if (state.silent.isEmpty()) Text(stringResource(if (byText) R.string.catalog_nothing_text else R.string.catalog_nothing), color = muted)
}

@Composable
private fun CatalogRow(book: CatalogBook, cover: ImageBitmap?, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        // The place stays empty until the picture is there, so that nothing jumps under the finger.
        Box(Modifier.size(width = 52.dp, height = 78.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.extraSmall)) {
            if (cover != null) Image(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(book.title, style = MaterialTheme.typography.titleSmall)
            if (book.authors.isNotEmpty()) Text(book.authors.joinToString(", "), color = muted, style = MaterialTheme.typography.bodySmall)
            Text(listOfNotNull(book.year?.toString(), book.source).joinToString(", "), color = muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
