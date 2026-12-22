package io.github.granuch.tomesmith.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.settings.TextSettings
import io.github.granuch.tomesmith.ui.pageText
import java.io.File

/** A panel over the lower part of the page. A tap outside closes it. */
@Composable
internal fun BottomPanel(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClickLabel = stringResource(R.string.close), onClick = onClose)) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = maxHeight * 0.6f)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(interactionSource = null, indication = null, onClick = {})
                .semantics { paneTitle = title },
        ) {
            HorizontalDivider()
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)), content = content)
        }
    }
}

/** Words in the font of the book, a little smaller than the text, as in print. */
@Composable
internal fun ColumnScope.PanelText(words: String, text: TextSettings, ownFont: File?, bottom: Dp) {
    Column(
        modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, top = 18.dp, end = 24.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val size = (text.size * 0.9f).sp
        for (line in words.split('\n')) {
            Text(
                text = line,
                color = MaterialTheme.colorScheme.pageText,
                fontFamily = fontFamily(text.font, ownFont),
                fontSize = size,
                lineHeight = size * (text.lineHeight / 100f),
            )
        }
    }
}

/** A footnote. [onShow] leads to its place in the book and is null when it has none. */
@Composable
internal fun NotePanel(note: String, text: TextSettings, ownFont: File?, onShow: (() -> Unit)?, onClose: () -> Unit) {
    BottomPanel(stringResource(R.string.footnote), onClose) {
        PanelText(note, text, ownFont, bottom = if (onShow == null) 20.dp else 8.dp)
        if (onShow != null) {
            Box(Modifier.height(48.dp).clickable(onClick = onShow, role = Role.Button).padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.show_in_book), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
