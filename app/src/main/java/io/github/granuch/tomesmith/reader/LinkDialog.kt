package io.github.granuch.tomesmith.reader

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R

/** Shows where a link really leads before the book is left: the words on the page may say something else. */
@Composable
internal fun LinkDialog(address: String, onOpen: () -> Unit, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    confirmButton = { TextButton(onOpen) { Text(stringResource(R.string.open_link)) } },
    dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    title = { Text(stringResource(R.string.leave_book), style = MaterialTheme.typography.titleLarge) },
    text = { Text(address, Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) },
)
