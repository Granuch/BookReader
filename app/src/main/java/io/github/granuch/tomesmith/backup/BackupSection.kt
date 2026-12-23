package io.github.granuch.tomesmith.backup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.BackupFile
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.dateAndTime
import io.github.granuch.tomesmith.ui.duration

data class BackupSettings(val folderName: String?, val lastBackupAt: Long?, val state: BackupState)

@Composable
fun BackupSection(backup: BackupSettings, onChooseFolder: () -> Unit, onBackUp: () -> Unit, onRestore: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.backup_about), color = muted)
        if (backup.folderName == null) {
            ActionButton(stringResource(R.string.choose_backup_folder), onChooseFolder, Modifier.padding(top = 6.dp))
            return@Column
        }
        Text(stringResource(R.string.backup_folder, backup.folderName))
        Text(
            when {
                backup.state == BackupState.RUNNING -> stringResource(R.string.backup_running)
                backup.state == BackupState.FAILED -> stringResource(R.string.backup_failed, backup.folderName)
                backup.state == BackupState.BOOKS_FAILED -> stringResource(R.string.backup_books_failed, backup.folderName)
                backup.lastBackupAt == null -> stringResource(R.string.backup_never)
                else -> stringResource(R.string.backup_last, dateAndTime(backup.lastBackupAt))
            },
        )
        ActionButton(stringResource(R.string.back_up_now), onBackUp, Modifier.padding(top = 6.dp), enabled = backup.state != BackupState.RUNNING)
        // Text buttons have an inner margin; without it they line up with the text above.
        Column(Modifier.padding(top = 4.dp)) {
            QuietAction(stringResource(R.string.restore), onRestore)
            QuietAction(stringResource(R.string.change_backup_folder), onChooseFolder)
        }
    }
}

@Composable
private fun QuietAction(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).wrapContentHeight(Alignment.CenterVertically),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
fun RestoreDialog(step: RestoreStep, onChoose: (BackupFile) -> Unit, onConfirm: (PreparedRestore) -> Unit, onClose: () -> Unit) {
    val close = @Composable { TextButton(onClose) { Text(stringResource(R.string.cancel)) } }
    when (step) {
        RestoreStep.Closed -> Unit
        RestoreStep.Working -> AlertDialog(onClose, confirmButton = {}, text = { Text(stringResource(R.string.please_wait)) })
        is RestoreStep.Choose -> AlertDialog(
            onDismissRequest = onClose,
            confirmButton = close,
            title = { Text(stringResource(R.string.restore_choose), style = MaterialTheme.typography.titleLarge) },
            text = {
                if (step.files.isEmpty()) Text(stringResource(R.string.restore_empty))
                LazyColumn {
                    items(step.files, key = { it.documentId }) { file ->
                        Text(
                            text = file.name.removeSuffix(".zip"),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onChoose(file) }.wrapContentHeight(Alignment.CenterVertically),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            },
        )
        is RestoreStep.Confirm -> {
            val info = step.prepared.info
            AlertDialog(
                onDismissRequest = onClose,
                confirmButton = { TextButton({ onConfirm(step.prepared) }) { Text(stringResource(R.string.restore_confirm)) } },
                dismissButton = close,
                title = { Text(dateAndTime(info.createdAt), style = MaterialTheme.typography.titleLarge) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(pluralStringResource(R.plurals.book_count, info.summary.books, info.summary.books))
                        Text(stringResource(R.string.restore_statuses, info.summary.reading, info.summary.finished))
                        Text(stringResource(R.string.restore_time, duration(info.summary.readMs)))
                        val missing = step.prepared.missing.size
                        if (info.books.isNotEmpty()) Text(stringResource(R.string.restore_books, info.books.size - missing, info.books.size))
                        if (missing > 0) Text(pluralStringResource(R.plurals.restore_books_missing, missing, missing))
                        Text(stringResource(R.string.restore_warning), Modifier.padding(top = 8.dp))
                    }
                },
            )
        }
        is RestoreStep.Failed -> AlertDialog(
            onDismissRequest = onClose,
            confirmButton = { TextButton(onClose) { Text(stringResource(R.string.close)) } },
            text = {
                Text(
                    stringResource(
                        when (step) {
                            RestoreStep.Failed.FOLDER -> R.string.restore_failed_folder
                            RestoreStep.Failed.NOT_A_BACKUP -> R.string.restore_failed_file
                            RestoreStep.Failed.NOT_SAVED -> R.string.restore_failed_save
                        },
                    ),
                )
            },
        )
    }
}
