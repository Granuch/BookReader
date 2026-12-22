package io.github.granuch.tomesmith.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The name of a screen with an optional quiet [note] on the same line. */
@Composable
fun ScreenHeader(title: String, modifier: Modifier = Modifier, note: String? = null) {
    Row(modifier.padding(top = 16.dp, bottom = 12.dp)) {
        Text(title, Modifier.alignByBaseline().semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        if (note != null) {
            Text(
                text = note,
                modifier = Modifier.alignByBaseline().padding(start = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
fun ActionButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick, modifier.heightIn(min = 48.dp), enabled, shape = MaterialTheme.shapes.small) { Text(text) }
}

/** A length of time in hours and minutes. */
@Composable
fun duration(ms: Long): String {
    val minutes = (ms / 60_000).toInt()
    return when {
        ms == 0L -> stringResource(R.string.minutes, 0)
        minutes == 0 -> stringResource(R.string.less_than_minute)
        minutes < 60 -> stringResource(R.string.minutes, minutes)
        minutes % 60 == 0 -> stringResource(R.string.hours, minutes / 60)
        else -> stringResource(R.string.hours_minutes, minutes / 60, minutes % 60)
    }
}

/** A moment in the current time zone, for example "22 December 2026, 21:40". */
@Composable
fun dateAndTime(time: Long): String {
    val format = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.forLanguageTag(stringResource(R.string.language)))
    return format.format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))
}
