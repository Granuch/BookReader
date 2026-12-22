package io.github.granuch.tomesmith.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.ActionButton

/** Shows the [form] for one book after another, with the choices about the book above it. */
@Composable
fun ReviewScreen(review: Review, onSkip: (Long) -> Unit, onLeave: (Long) -> Unit, onDone: () -> Unit, contentPadding: PaddingValues, form: @Composable (Long) -> Unit) {
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        val book = review.current
        if (book == null) {
            Column(Modifier.padding(20.dp)) {
                Text(stringResource(R.string.review_done), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.review_done_about), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                ActionButton(stringResource(R.string.review_close), onDone)
            }
            return
        }
        Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.review_position, review.position + 1, review.books.size), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton({ onLeave(book) }) { Text(stringResource(R.string.review_leave)) }
            TextButton({ onSkip(book) }) { Text(stringResource(R.string.review_skip)) }
        }
        HorizontalDivider()
        // Everything that was typed belongs to one book.
        key(book) { form(book) }
    }
}
