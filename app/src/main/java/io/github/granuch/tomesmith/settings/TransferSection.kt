package io.github.granuch.tomesmith.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.library.TransferPlan
import io.github.granuch.tomesmith.ui.ActionButton

@Composable
fun TransferSection(onSearch: () -> Unit) {
    Text(stringResource(R.string.transfer_about), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(12.dp))
    ActionButton(stringResource(R.string.transfer_search), onSearch)
}

@Composable
fun TransferDialog(state: TransferState, onConfirm: () -> Unit, onClose: () -> Unit) {
    val close: @Composable () -> Unit = { TextButton(onClose) { Text(stringResource(R.string.close)) } }
    val cancel: @Composable () -> Unit = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } }
    when (state) {
        TransferState.Idle -> Unit
        is TransferState.Searching -> AlertDialog(
            onDismissRequest = onClose,
            confirmButton = cancel,
            // A tap next to the dialog must not stop the work.
            properties = DialogProperties(dismissOnClickOutside = false),
            text = { Text(if (state.total == 0) stringResource(R.string.please_wait) else stringResource(R.string.transfer_searching, state.done + 1, state.total)) },
        )
        TransferState.Failed -> AlertDialog(onDismissRequest = onClose, confirmButton = close, text = { Text(stringResource(R.string.transfer_failed)) })
        is TransferState.Done -> AlertDialog(
            onDismissRequest = onClose,
            confirmButton = close,
            text = { Text(pluralStringResource(R.plurals.transfer_done, state.books, state.books)) },
        )
        is TransferState.Found -> if (state.plan.books.isEmpty()) {
            AlertDialog(onDismissRequest = onClose, confirmButton = close, text = { Column { Text(stringResource(R.string.transfer_nothing)); Remarks(state.plan) } })
        } else {
            AlertDialog(
                onDismissRequest = onClose,
                confirmButton = { TextButton(onConfirm) { Text(stringResource(R.string.transfer_confirm)) } },
                dismissButton = cancel,
                title = { Text(pluralStringResource(R.plurals.transfer_found, state.plan.books.size, state.plan.books.size), style = MaterialTheme.typography.titleLarge) },
                text = {
                    Column {
                        LazyColumn(Modifier.heightIn(max = 360.dp)) {
                            items(state.plan.books) { book ->
                                Row(Modifier.padding(vertical = 6.dp)) {
                                    Text(book.title, Modifier.weight(1f).padding(end = 12.dp), color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(stringResource(R.string.transfer_change, book.from, book.to))
                                }
                            }
                        }
                        Remarks(state.plan)
                    }
                },
            )
        }
    }
}

/** What the list does not show. */
@Composable
private fun Remarks(plan: TransferPlan) {
    if (plan.missing > 0) Text(pluralStringResource(R.plurals.transfer_missing, plan.missing, plan.missing), Modifier.padding(top = 12.dp))
    if (plan.failed > 0) Text(pluralStringResource(R.plurals.broken_files, plan.failed, plan.failed), Modifier.padding(top = 8.dp))
}
