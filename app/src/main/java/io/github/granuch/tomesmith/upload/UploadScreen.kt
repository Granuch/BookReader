package io.github.granuch.tomesmith.upload

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.MenuButton

/** Android 17 asks before an app may listen in the local network. Older versions do not know the question. */
const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
val needsLocalNetworkPermission: Boolean get() = Build.VERSION.SDK_INT >= 37

/** [allowed] is false when the user has refused access to the local network. */
@Composable
fun UploadScreen(state: UploadState, events: List<UploadEvent>, allowed: Boolean, onAllow: () -> Unit, onStart: () -> Unit, onBack: () -> Unit, contentPadding: PaddingValues) {
    val view = LocalView.current
    // With a dark screen the server stops, in the middle of a book.
    DisposableEffect(view, state is UploadState.Running) {
        view.keepScreenOn = state is UploadState.Running
        onDispose { view.keepScreenOn = false }
    }
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_back, R.string.back, onBack)
            Text(stringResource(R.string.upload_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            item(key = "server") {
                Column(Modifier.padding(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!allowed) {
                        Text(stringResource(R.string.upload_permission))
                        ActionButton(stringResource(R.string.upload_allow), onAllow)
                    } else {
                        Server(state, onStart)
                    }
                }
            }
            items(events) { event ->
                HorizontalDivider()
                EventLine(event)
            }
        }
    }
}

@Composable
private fun Server(state: UploadState, onStart: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    when (state) {
        UploadState.Starting -> Text(stringResource(R.string.please_wait), color = quiet)
        UploadState.NoWifi -> Text(stringResource(R.string.upload_no_wifi))
        UploadState.Failed -> Again(R.string.upload_cannot_start, onStart)
        is UploadState.Ended -> Again(if (state.guessed) R.string.upload_guessed else R.string.upload_forgotten, onStart)
        is UploadState.Running -> {
            Text(stringResource(R.string.upload_open))
            Text(state.address, style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.upload_enter_code))
            // In two groups it is easier to copy.
            Text(state.code.chunked(3).joinToString("\u00A0"), style = MaterialTheme.typography.headlineLarge)
            Text(stringResource(R.string.upload_warning))
            Text(stringResource(R.string.upload_about), color = quiet)
            // Eight bytes are more than anybody can imitate, and still few enough to compare.
            Text(stringResource(R.string.upload_fingerprint, state.fingerprint.take(23)), color = quiet, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Again(text: Int, onStart: () -> Unit) {
    Text(stringResource(text))
    ActionButton(stringResource(R.string.upload_again), onStart)
}

@Composable
private fun EventLine(event: UploadEvent) {
    val (title, result) = when (event) {
        is UploadEvent.Entered -> stringResource(R.string.upload_entered) to null
        is UploadEvent.WrongCode -> stringResource(R.string.upload_wrong_code) to null
        is UploadEvent.File -> event.name to stringResource(event.result.label)
    }
    Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = if (result != null) FontWeight.SemiBold else null)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            val style = MaterialTheme.typography.bodySmall
            Text(result.orEmpty(), Modifier.weight(1f), color = quiet, style = style)
            Text(event.from, Modifier.padding(start = 12.dp), color = quiet, style = style)
        }
    }
}

private val Received.label: Int
    get() = when (this) {
        Received.ADDED -> R.string.upload_added
        Received.NOT_A_BOOK -> R.string.upload_not_a_book
        Received.PROTECTED -> R.string.error_protected
        Received.TOO_LARGE -> R.string.error_too_large
        Received.NO_SPACE -> R.string.upload_no_space
        Received.FAILED -> R.string.upload_failed
    }
