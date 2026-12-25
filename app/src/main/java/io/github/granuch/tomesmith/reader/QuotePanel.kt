package io.github.granuch.tomesmith.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.data.QuoteEntity
import io.github.granuch.tomesmith.library.FormHeader
import io.github.granuch.tomesmith.settings.TextSettings
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.QuoteColors
import io.github.granuch.tomesmith.ui.quoteLine
import java.io.File

internal class PanelAction(@get:DrawableRes val icon: Int, @get:StringRes val label: Int, val onClick: () -> Unit)

/** Everything that can be done with a piece of text, side by side. */
@Composable
internal fun PanelActions(actions: List<PanelAction>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        for (action in actions) {
            Column(
                modifier = Modifier.weight(1f).clickable(onClick = action.onClick, role = Role.Button).heightIn(min = 60.dp).padding(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(painterResource(action.icon), null, Modifier.size(22.dp))
                Text(stringResource(action.label), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** Lies on the side of the page where the selected text is not. */
@Composable
internal fun SelectionBar(top: Boolean, actions: List<PanelAction>, modifier: Modifier) {
    val side = if (top) WindowInsetsSides.Top else WindowInsetsSides.Bottom
    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).clickable(interactionSource = null, indication = null, onClick = {})) {
        if (!top) HorizontalDivider()
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + side))) { PanelActions(actions) }
        if (top) HorizontalDivider()
    }
}

/** In which form words of the book go to another app. */
@Composable
internal fun SharePanel(onText: () -> Unit, onPicture: () -> Unit, onClose: () -> Unit) {
    BottomPanel(stringResource(R.string.share), onClose) {
        PanelActions(listOf(PanelAction(R.drawable.ic_text, R.string.share_text, onText), PanelAction(R.drawable.ic_picture, R.string.share_picture, onPicture)))
    }
}

/** A quote that was tapped, with its note. */
@Composable
internal fun QuotePanel(quote: QuoteEntity, text: TextSettings, ownFont: File?, onColor: (QuoteColor) -> Unit, onNote: () -> Unit, onCopy: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    BottomPanel(stringResource(R.string.quote), onClose) {
        quote.note?.let {
            PanelText(it, text, ownFont, bottom = 12.dp)
            HorizontalDivider()
        }
        QuoteColors(QuoteColor.entries, quote.color, onColor, Modifier.padding(horizontal = 8.dp))
        HorizontalDivider()
        PanelActions(
            listOf(
                PanelAction(R.drawable.ic_note, R.string.note, onNote),
                PanelAction(R.drawable.ic_copy, R.string.copy, onCopy),
                PanelAction(R.drawable.ic_share, R.string.share, onShare),
                PanelAction(R.drawable.ic_delete, R.string.delete) { if (quote.note == null) onDelete() else asking = true },
            ),
        )
    }
    if (asking) DeleteQuoteDialog(onDelete, onClose = { asking = false })
}

/** Only for a quote with a note, because nobody could write that again. */
@Composable
internal fun DeleteQuoteDialog(onDelete: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton({ onClose(); onDelete() }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.quote_delete), style = MaterialTheme.typography.titleLarge) },
        text = { Text(stringResource(R.string.quote_delete_text), color = MaterialTheme.colorScheme.onSurface) },
    )
}

/** Words of the book in a list or above a note: a line at the side tells them from the user's own. */
@Composable
internal fun Quoted(words: String, maxLines: Int, modifier: Modifier = Modifier, line: Color = MaterialTheme.colorScheme.primary) {
    Text(
        text = words,
        modifier = modifier.drawBehind { drawRect(line, size = Size(2.dp.toPx(), size.height)) }.padding(start = 12.dp),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A quote in a list, with its note and a line about its [place]. A long one is cut off unless it is wanted [whole]. */
@Composable
internal fun QuoteRow(quote: QuoteEntity, onChoose: (() -> Unit)?, onRemove: () -> Unit, whole: Boolean = false, place: @Composable () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val lines = if (whole) Int.MAX_VALUE else 6
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(
            modifier = Modifier.weight(1f).clickable(enabled = onChoose != null) { onChoose?.invoke() }.padding(start = 20.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Quoted(quote.text, maxLines = lines, line = MaterialTheme.colorScheme.quoteLine(quote.color))
            quote.note?.let { Text(it, maxLines = lines, overflow = TextOverflow.Ellipsis) }
            place()
        }
        MenuButton(R.drawable.ic_close, R.string.quote_delete, { if (quote.note == null) onRemove() else asking = true })
    }
    if (asking) DeleteQuoteDialog(onRemove, onClose = { asking = false })
}

/** Writes a note about [quoted]. [note] is null for a new one. */
@Composable
internal fun NoteEditor(quoted: String, note: String?, onSave: (String) -> Unit, onClose: () -> Unit) {
    val words = rememberTextFieldState(note.orEmpty())
    val entered = words.text.toString()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .clickable(interactionSource = null, indication = null, onClick = {})
            // The insets include the keyboard.
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        FormHeader(
            title = stringResource(if (note == null) R.string.note_new else R.string.note_edit),
            changed = entered != note.orEmpty(),
            valid = note != null || entered.isNotBlank(),
            onSave = { onSave(entered) },
            onBack = onClose,
        )
        HorizontalDivider()
        Quoted(quoted, maxLines = 4, Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
        BasicTextField(
            state = words,
            modifier = Modifier.weight(1f).fillMaxWidth().focusRequester(focus),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorator = { field ->
                Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                    Box {
                        if (entered.isEmpty()) Text(stringResource(R.string.note_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                        field()
                    }
                }
            },
        )
    }
}

internal fun copy(context: Context, words: String) {
    // Android itself shows what was copied.
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, words))
}

internal fun share(context: Context, words: String) {
    // Android closes an app that hands over about half a million letters at once.
    if (words.length > 200_000) return Toast.makeText(context, R.string.share_too_long, Toast.LENGTH_LONG).show()
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, words), null))
}
