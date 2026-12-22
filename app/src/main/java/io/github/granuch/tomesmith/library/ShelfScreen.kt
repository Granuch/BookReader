package io.github.granuch.tomesmith.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.CheckRow
import io.github.granuch.tomesmith.ui.SectionTitle
import java.io.File

/** The name of a shelf and all books with a tick for those on it. */
@Composable
fun ShelfScreen(form: ShelfForm, coverFile: (String) -> File, onSave: (String, Set<Long>) -> Unit, onRemove: () -> Unit, onBack: () -> Unit, contentPadding: PaddingValues) {
    val name = rememberTextFieldState(form.name)
    // A list, because Android can keep it when the screen is turned.
    var chosen by rememberSaveable { mutableStateOf(form.chosen.toList()) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val taken = form.isTaken(name.text.toString())
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (form.isNew && name.text.isEmpty()) focus.requestFocus() }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            confirmButton = { TextButton(onRemove) { Text(stringResource(R.string.remove)) } },
            dismissButton = { TextButton({ removing = false }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.shelf_remove_title, form.name), style = MaterialTheme.typography.titleLarge) },
            text = { Text(stringResource(R.string.shelf_remove_text)) },
        )
    }
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        FormHeader(
            title = stringResource(if (form.isNew) R.string.shelf_new else R.string.shelf_edit),
            changed = name.text.toString() != form.name || chosen.toSet() != form.chosen,
            valid = name.text.isNotBlank() && !taken,
            onSave = { onSave(name.text.toString(), chosen.toSet()) },
            onBack = onBack,
        )
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            item(key = "top") {
                Column {
                    OutlinedTextField(
                        state = name,
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        label = { Text(stringResource(R.string.shelf_name)) },
                        supportingText = if (taken) ({ Text(stringResource(R.string.shelf_name_taken), style = MaterialTheme.typography.bodySmall) }) else null,
                        isError = taken,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    )
                    if (!form.isNew) TextButton({ removing = true }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.shelf_remove)) }
                    SectionTitle(stringResource(R.string.shelf_books))
                }
            }
            items(form.books, key = { it.id }) { book ->
                CheckRow(book.id in chosen, { on -> chosen = if (on) chosen + book.id else chosen - book.id }) {
                    Cover(book, coverFile, ScanState.IDLE, Modifier.padding(vertical = 6.dp).width(48.dp))
                    Column(Modifier.weight(1f)) {
                        Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Authors(book)
                    }
                }
            }
        }
    }
}
