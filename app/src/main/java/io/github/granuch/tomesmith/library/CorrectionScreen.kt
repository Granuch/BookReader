package io.github.granuch.tomesmith.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.book.BookClues
import io.github.granuch.tomesmith.book.isPlaceholder
import io.github.granuch.tomesmith.catalog.CatalogBook
import io.github.granuch.tomesmith.catalog.CatalogPanel
import io.github.granuch.tomesmith.catalog.CatalogState
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.ui.BookCover
import io.github.granuch.tomesmith.ui.MenuButton
import java.io.File

/** A form for what the file says wrong about the book. */
@Composable
fun CorrectionScreen(
    form: BookForm,
    cover: CoverChoice,
    coverFailed: Boolean,
    coverFile: (String) -> File,
    onPickCover: () -> Unit,
    onCoverFromFile: () -> Unit,
    catalog: CatalogState,
    hasKey: Boolean,
    clues: BookClues?,
    kin: LibraryBook?,
    onLookInside: () -> Unit,
    onSearch: (title: String, author: String, isbn: String) -> Unit,
    onSearchText: (List<String>) -> Unit,
    onChoose: (CatalogBook) -> Unit,
    onCloseCatalog: () -> Unit,
    onSave: (BookFields) -> Unit,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
    /** Begins with the search instead of the form. */
    searchFirst: Boolean = false,
) {
    var searching by rememberSaveable { mutableStateOf(searchFirst) }
    val title = rememberTextFieldState(form.current.title)
    val authors = rememberTextFieldState(form.current.authors)
    val series = rememberTextFieldState(form.current.series)
    val number = rememberTextFieldState(form.current.number)
    val annotation = rememberTextFieldState(form.current.annotation)
    // What a catalogue has written there may be replaced by the next choice, but not the words of the user.
    var foundAnnotation by rememberSaveable { mutableStateOf("") }
    val entered = BookFields(title.text.toString(), authors.text.toString(), series.text.toString(), number.text.toString(), annotation.text.toString())
    val numberFits = series.text.isBlank() || isSeriesNumber(entered.number)
    if (searching) {
        val close = {
            searching = false
            onCloseCatalog()
        }
        Box(Modifier.padding(contentPadding)) {
            CatalogPanel(
                title = entered.title,
                author = entered.authors.lineSequence().firstOrNull().orEmpty(),
                hasKey = hasKey,
                clues = clues,
                kin = kin,
                state = catalog,
                onLookInside = onLookInside,
                onSearch = onSearch,
                onSearchText = onSearchText,
                onChoose = { book ->
                    title.setTextAndPlaceCursorAtEnd(book.title)
                    if (book.authors.isNotEmpty()) authors.setTextAndPlaceCursorAtEnd(book.authors.joinToString("\n"))
                    if (annotation.text.isBlank() || annotation.text.toString() == foundAnnotation) {
                        foundAnnotation = book.annotation.orEmpty()
                        // A catalogue that says nothing about the book must not leave the words about another one.
                        annotation.setTextAndPlaceCursorAtEnd(foundAnnotation)
                    }
                    searching = false
                    onChoose(book)
                },
                onKin = { book ->
                    val filled = entered.like(book, clues ?: BookClues())
                    title.setTextAndPlaceCursorAtEnd(filled.title)
                    authors.setTextAndPlaceCursorAtEnd(filled.authors)
                    series.setTextAndPlaceCursorAtEnd(filled.series)
                    number.setTextAndPlaceCursorAtEnd(filled.number)
                    close()
                },
                onWords = { words, person ->
                    title.setTextAndPlaceCursorAtEnd(words)
                    // Whoever has made a file without a title is not its author.
                    if (person.isNotBlank() || isPlaceholder(entered.title)) authors.setTextAndPlaceCursorAtEnd(person)
                    close()
                },
                onClear = onCloseCatalog,
                onClose = close,
            )
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        FormHeader(stringResource(R.string.correct_title), changed = entered != form.current || cover != CoverChoice.Keep, valid = numberFits, onSave = { onSave(entered) }, onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.correct_about), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton({ searching = true }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.catalog_open)) }
            CoverField(form, cover, coverFailed, coverFile, onPickCover, onCoverFromFile)
            Field(title, R.string.field_title, form.file.title)
            Field(authors, R.string.field_authors, form.file.authors, lines = TextFieldLineLimits.MultiLine(1, 5))
            Field(series, R.string.field_series, form.file.series)
            Field(
                number, R.string.field_number, form.file.number,
                enabled = series.text.isNotBlank(),
                error = if (numberFits) null else stringResource(R.string.field_number_wrong),
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            )
            Field(annotation, R.string.book_annotation, form.file.annotation, lines = TextFieldLineLimits.MultiLine(1, 8))
            if (entered != form.file) {
                TextButton(
                    onClick = {
                        title.setTextAndPlaceCursorAtEnd(form.file.title)
                        authors.setTextAndPlaceCursorAtEnd(form.file.authors)
                        series.setTextAndPlaceCursorAtEnd(form.file.series)
                        number.setTextAndPlaceCursorAtEnd(form.file.number)
                        annotation.setTextAndPlaceCursorAtEnd(form.file.annotation)
                    },
                    contentPadding = PaddingValues(0.dp),
                ) { Text(stringResource(R.string.correct_reset)) }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun CoverField(form: BookForm, choice: CoverChoice, failed: Boolean, coverFile: (String) -> File, onPick: () -> Unit, onFromFile: () -> Unit) {
    val book = form.book
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (choice is CoverChoice.New) {
            Image(choice.preview, null, Modifier.padding(end = 14.dp).width(84.dp).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.extraSmall), contentScale = ContentScale.Crop)
        } else {
            val name = if (choice == CoverChoice.FromFile) form.fileCover else book.coverFile
            BookCover(name?.let(coverFile), book.title, book.authors, book.id, 0f, null, Modifier.width(98.dp))
        }
        Column {
            TextButton(onPick) { Text(stringResource(R.string.cover_pick)) }
            // Only when there is another one that could come back.
            if (choice is CoverChoice.New || choice == CoverChoice.Keep && form.ownCover) TextButton(onFromFile) { Text(stringResource(R.string.cover_from_file)) }
            if (failed) Text(stringResource(R.string.cover_failed), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** The top of a form: the way back, which asks when something would be lost, and the button that saves. */
@Composable
internal fun FormHeader(title: String, changed: Boolean, valid: Boolean, onSave: () -> Unit, onBack: () -> Unit) {
    var leaving by rememberSaveable { mutableStateOf(false) }
    val leave = { if (changed) leaving = true else onBack() }
    BackHandler(enabled = changed, leave)
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            confirmButton = { TextButton(onBack) { Text(stringResource(R.string.discard)) } },
            dismissButton = { TextButton({ leaving = false }) { Text(stringResource(R.string.cancel)) } },
            text = { Text(stringResource(R.string.discard_title), color = MaterialTheme.colorScheme.onSurface) },
        )
    }
    Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        MenuButton(R.drawable.ic_back, R.string.cancel, leave)
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        TextButton(onSave, enabled = valid) { Text(stringResource(R.string.save)) }
    }
}

/** Shows the value from the file as soon as the field differs from it. */
@Composable
private fun Field(
    state: TextFieldState,
    label: Int,
    inFile: String,
    lines: TextFieldLineLimits = TextFieldLineLimits.SingleLine,
    enabled: Boolean = true,
    error: String? = null,
    keyboard: KeyboardOptions = KeyboardOptions(
        capitalization = KeyboardCapitalization.Sentences,
        imeAction = if (lines == TextFieldLineLimits.SingleLine) ImeAction.Next else ImeAction.Default,
    ),
) {
    val note = when {
        error != null -> error
        state.text.toString() == inFile -> null
        inFile.isEmpty() -> stringResource(R.string.field_in_file_none)
        else -> stringResource(R.string.field_in_file, inFile.replace("\n", ", "))
    }
    OutlinedTextField(
        state = state,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(stringResource(label)) },
        supportingText = note?.let { { Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) } },
        isError = error != null,
        lineLimits = lines,
        keyboardOptions = keyboard,
    )
}
