package io.github.granuch.tomesmith.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.settings.LATEST_RELEASE
import io.github.granuch.tomesmith.ui.browse

/** Leads through an update. Only its buttons end it, so that a careless tap does not throw the download away. */
@Composable
fun UpdateDialog(state: UpdateState, updater: AppUpdater, backupFolder: String?, onChooseFolder: () -> Unit) {
    val context = LocalContext.current
    val cancel = @Composable { TextButton(updater::close) { Text(stringResource(R.string.cancel)) } }
    when (state) {
        UpdateState.Closed -> Unit
        UpdateState.Looking, UpdateState.Checking -> Step(stringResource(R.string.please_wait), cancel)
        is UpdateState.Offer -> AlertDialog(
            onDismissRequest = updater::close,
            confirmButton = { TextButton(updater::start) { Text(stringResource(R.string.version_update)) } },
            dismissButton = cancel,
            title = { Text(stringResource(R.string.settings_version, state.version.toString()), style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    if (state.news.isNullOrEmpty()) Text(stringResource(R.string.update_no_news)) else News(state.news, Modifier.weight(1f, fill = false))
                    Text(stringResource(R.string.update_about), Modifier.padding(top = 12.dp))
                }
            },
        )
        UpdateState.NeedsPermission -> AlertDialog(
            onDismissRequest = {},
            confirmButton = { TextButton({ openPermission(context) }) { Text(stringResource(R.string.update_permission_open)) } },
            dismissButton = cancel,
            text = { Text(stringResource(R.string.update_permission)) },
        )
        is UpdateState.Downloading -> {
            KeepScreenOn()
            AlertDialog(
                onDismissRequest = {},
                confirmButton = cancel,
                text = {
                    Column {
                        val total = state.total
                        if (total == null || total == 0L) {
                            Text(stringResource(R.string.update_downloading))
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
                        } else {
                            Text(stringResource(R.string.update_downloaded, megabytes(state.loaded), megabytes(total)))
                            LinearProgressIndicator({ state.loaded.toFloat() / total }, Modifier.fillMaxWidth().padding(vertical = 12.dp))
                        }
                        Text(stringResource(R.string.update_stay))
                    }
                },
            )
        }
        UpdateState.BackingUp -> Step(stringResource(R.string.backup_running), cancel)
        is UpdateState.NoBackup -> AlertDialog(
            onDismissRequest = {},
            confirmButton = {
                if (state.reason == BackupGap.NO_FOLDER) {
                    TextButton(onChooseFolder) { Text(stringResource(R.string.choose_backup_folder)) }
                } else {
                    TextButton(updater::backUpAgain) { Text(stringResource(R.string.update_backup_again)) }
                    TextButton(onChooseFolder) { Text(stringResource(R.string.change_backup_folder)) }
                }
            },
            dismissButton = {
                TextButton(updater::goOnWithoutBackup) { Text(stringResource(R.string.update_without_backup)) }
                cancel()
            },
            text = {
                Text(
                    when (state.reason) {
                        BackupGap.NO_FOLDER -> stringResource(R.string.update_no_folder)
                        BackupGap.FAILED -> stringResource(R.string.update_backup_failed, backupFolder.orEmpty())
                        BackupGap.BOOKS_FAILED -> stringResource(R.string.backup_books_failed, backupFolder.orEmpty())
                    },
                )
            },
        )
        // Android cannot be stopped halfway any more, so there is no button.
        UpdateState.Installing -> Step(stringResource(R.string.update_installing)) { }
        UpdateState.Asking -> AlertDialog(
            onDismissRequest = {},
            confirmButton = { TextButton(updater::askAgain) { Text(stringResource(R.string.update_ask_again)) } },
            dismissButton = cancel,
            text = { Text(stringResource(R.string.update_asking)) },
        )
        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = updater::close,
            confirmButton = { TextButton(updater::close) { Text(stringResource(R.string.close)) } },
            dismissButton = { TextButton({ browse(context, LATEST_RELEASE) }) { Text(stringResource(R.string.version_get)) } },
            text = {
                Column {
                    Text(stringResource(state.problem.message))
                    Text(stringResource(R.string.update_nothing_changed), Modifier.padding(top = 8.dp))
                }
            },
        )
    }
}

/** What is new after an update, or that there was none. */
@Composable
fun GreetingDialog(greeting: Greeting?, onClose: () -> Unit) {
    if (greeting == null) return
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.close)) } },
        title = {
            val title = when (greeting) {
                is Greeting.News -> stringResource(R.string.news_title, greeting.version.toString())
                is Greeting.NotInstalled -> stringResource(R.string.update_not_installed_title)
            }
            Text(title, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            when (greeting) {
                is Greeting.News -> News(greeting.lines)
                is Greeting.NotInstalled -> Text(stringResource(R.string.update_not_installed, greeting.version.toString()))
            }
        },
    )
}

@Composable
private fun News(lines: List<NewsLine>, modifier: Modifier = Modifier) {
    LazyColumn(modifier.heightIn(max = 420.dp)) {
        items(lines) { line ->
            when (line) {
                is NewsLine.Version -> Text(stringResource(R.string.settings_version, line.text), Modifier.padding(top = 12.dp, bottom = 4.dp), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                is NewsLine.Heading -> Text(line.text, Modifier.padding(top = 10.dp, bottom = 2.dp), color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                is NewsLine.Point -> Text(stringResource(R.string.news_point, line.text), Modifier.padding(vertical = 3.dp))
                is NewsLine.Paragraph -> Text(line.text, Modifier.padding(vertical = 3.dp))
            }
        }
    }
}

@Composable
private fun Step(text: String, button: @Composable () -> Unit) = AlertDialog(onDismissRequest = {}, confirmButton = button, properties = DialogProperties(dismissOnClickOutside = false), text = { Text(text) })

/** With a dark screen Android may stop the download. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/** The page of Android where the user can allow this app to install others. */
private fun openPermission(context: Context) = try {
    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
} catch (e: ActivityNotFoundException) {
    Log.w("UpdateDialog", "There is no page for the permission", e)
    Toast.makeText(context, R.string.update_permission_missing, Toast.LENGTH_LONG).show()
}

/** Never less than one, so that a small rest does not look like nothing. */
private fun megabytes(bytes: Long): Int = if (bytes == 0L) 0 else (bytes / 1_000_000).toInt().coerceAtLeast(1)

private val UpdateProblem.message: Int
    get() = when (this) {
        UpdateProblem.DOWNLOAD -> R.string.update_failed_download
        UpdateProblem.TOO_LARGE -> R.string.update_failed_size
        UpdateProblem.NO_SPACE -> R.string.update_failed_space
        UpdateProblem.CHECKSUM -> R.string.update_failed_checksum
        UpdateProblem.DAMAGED -> R.string.update_failed_damaged
        UpdateProblem.OTHER_APP -> R.string.update_failed_app
        UpdateProblem.OTHER_SIGNATURE -> R.string.update_failed_signature
        UpdateProblem.NOT_NEWER -> R.string.update_failed_older
        UpdateProblem.STOPPED -> R.string.update_failed_stopped
        UpdateProblem.BLOCKED -> R.string.update_failed_blocked
        UpdateProblem.INSTALL -> R.string.update_failed_install
    }
