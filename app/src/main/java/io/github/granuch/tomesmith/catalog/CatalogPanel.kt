package io.github.granuch.tomesmith.catalog

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.MenuButton

/**
 * Looks a book up in the open catalogue. The user sees and can change the words before they are sent, and
 * what is chosen only goes back into the form.
 */
@Composable
fun CatalogPanel(title: String, author: String, hasKey: Boolean, state: CatalogState, onSearch: (title: String, author: String) -> Unit, onChoose: (CatalogBook) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val titleWords = rememberTextFieldState(title)
    val authorWords = rememberTextFieldState(author)
    val keyboard = LocalSoftwareKeyboardController.current
    val search = {
        keyboard?.hide()
        onSearch(titleWords.text.toString(), authorWords.text.toString())
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_back, R.string.back, onClose)
            Text(stringResource(R.string.catalog_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            item(key = "words") {
                Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(if (hasKey) R.string.catalog_about_both else R.string.catalog_about), color = muted)
                    val keys = KeyboardOptions(imeAction = ImeAction.Search)
                    OutlinedTextField(titleWords, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.field_title)) }, lineLimits = TextFieldLineLimits.SingleLine, keyboardOptions = keys, onKeyboardAction = { search() })
                    OutlinedTextField(authorWords, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.catalog_author)) }, lineLimits = TextFieldLineLimits.SingleLine, keyboardOptions = keys, onKeyboardAction = { search() })
                    ActionButton(stringResource(R.string.catalog_search), search, enabled = state != CatalogState.Searching && (titleWords.text.isNotBlank() || authorWords.text.isNotBlank()))
                    when (state) {
                        CatalogState.Idle -> Unit
                        CatalogState.Searching -> Text(stringResource(R.string.please_wait), color = muted)
                        is CatalogState.Found -> {
                            if (state.keyRefused) Text(stringResource(R.string.catalog_key_refused))
                            for (name in state.silent) if (!state.keyRefused || name != "Google Books") Text(stringResource(R.string.catalog_failed, name))
                            // When nobody has answered, nobody can say that the book is unknown.
                            if (state.books.isNotEmpty()) Text(stringResource(R.string.catalog_choose), color = muted) else if (state.silent.isEmpty()) Text(stringResource(R.string.catalog_nothing), color = muted)
                        }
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
