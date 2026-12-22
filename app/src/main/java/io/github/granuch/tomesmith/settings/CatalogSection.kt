package io.github.granuch.tomesmith.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.ActionButton

/** The way to the [bare] books without data, and a second catalogue for them. The key itself is never shown again. */
@Composable
fun CatalogSection(hasKey: Boolean, bare: Int, onReview: () -> Unit, onKey: (String) -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    if (bare > 0) {
        Text(pluralStringResource(R.plurals.review_found, bare, bare), color = quiet)
        Spacer(Modifier.height(12.dp))
        ActionButton(stringResource(R.string.review_begin), onReview)
        Spacer(Modifier.height(20.dp))
    }
    Text(stringResource(if (hasKey) R.string.catalog_key_there else R.string.catalog_key_about), color = quiet)
    Spacer(Modifier.height(12.dp))
    if (hasKey) {
        ActionButton(stringResource(R.string.catalog_key_remove), { onKey("") })
        return
    }
    var entering by rememberSaveable { mutableStateOf(false) }
    val key = rememberTextFieldState()
    if (!entering) {
        ActionButton(stringResource(R.string.catalog_key_enter), { entering = true })
        return
    }
    OutlinedTextField(key, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.catalog_key)) }, lineLimits = TextFieldLineLimits.SingleLine)
    Spacer(Modifier.height(12.dp))
    ActionButton(stringResource(R.string.save), {
        onKey(key.text.toString())
        key.clearText()
        entering = false
    }, enabled = key.text.isNotBlank())
}
