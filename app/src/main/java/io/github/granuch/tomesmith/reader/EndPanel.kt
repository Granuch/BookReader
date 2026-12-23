package io.github.granuch.tomesmith.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.library.Authors
import io.github.granuch.tomesmith.library.Cover
import io.github.granuch.tomesmith.library.EndOfBook
import io.github.granuch.tomesmith.library.ScanState
import io.github.granuch.tomesmith.library.seriesLine
import io.github.granuch.tomesmith.library.skippedVolumes
import io.github.granuch.tomesmith.ui.ActionButton
import java.io.File
import kotlinx.coroutines.flow.StateFlow

/** What can be done after the last page. */
class EndActions(
    val state: StateFlow<EndOfBook?>,
    val coverFile: (String) -> File,
    val onRead: (Long) -> Unit,
    val onFavorite: (Boolean) -> Unit,
    val onLibrary: () -> Unit,
)

/** Shown when somebody wants to turn the last page. */
@Composable
internal fun EndPanel(actions: EndActions, onClose: () -> Unit) {
    // Asked only here: during the reading this would be a question to the database for every page.
    val end by actions.state.collectAsStateWithLifecycle()
    val shown = end ?: return
    val title = stringResource(R.string.end_title)
    BottomPanel(title, onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 8.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            val next = shown.next
            if (next != null) {
                Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(next.book, actions.coverFile, ScanState.IDLE, Modifier.width(76.dp))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(stringResource(R.string.end_next), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        Text(next.book.title, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Authors(next.book)
                        next.book.series?.let { Text(seriesLine(it, next.book.seriesNumber), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                    }
                }
                next.skipped?.let { Text(skippedVolumes(it), Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                ActionButton(stringResource(R.string.read_book), { actions.onRead(next.book.id) }, Modifier.fillMaxWidth().padding(top = 16.dp))
            } else if (shown.book.series != null && shown.book.seriesNumber != null) {
                Text(stringResource(R.string.end_no_next), Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.heightIn(min = 6.dp))
            val star = shown.book.favorite
            Line(if (star) R.drawable.ic_star_set else R.drawable.ic_star, if (star) R.string.end_favorite_remove else R.string.end_favorite_add) { actions.onFavorite(!star) }
            Line(R.drawable.ic_library, R.string.back_to_library, actions.onLibrary)
        }
    }
}

@Composable
private fun Line(icon: Int, label: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick, role = Role.Button).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(22.dp))
        Text(stringResource(label), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelLarge)
    }
}
