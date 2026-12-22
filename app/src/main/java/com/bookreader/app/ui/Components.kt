package com.bookreader.app.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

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
fun ActionButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick, modifier.heightIn(min = 48.dp), shape = MaterialTheme.shapes.small) { Text(text) }
}
