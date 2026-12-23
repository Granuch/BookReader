package io.github.granuch.tomesmith.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import java.time.Instant
import java.time.LocalDate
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

/** The parts of a screen by their names; the chosen one is underlined. */
@Composable
fun TextTabs(names: List<String>, current: Int, onChoose: (Int) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp).selectableGroup()) {
            names.forEachIndexed { i, name ->
                val selected = i == current
                val line = MaterialTheme.colorScheme.primary
                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .selectable(selected, role = Role.Tab, onClick = { onChoose(i) })
                        .drawBehind { if (selected) drawRect(line, Offset(12.dp.toPx(), size.height - 3.dp.toPx()), Size(size.width - 24.dp.toPx(), 3.dp.toPx())) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = name,
                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.Bold else null,
                    )
                }
            }
        }
        HorizontalDivider()
    }
}

/** The name of a part of a screen. */
@Composable
fun SectionTitle(text: String) {
    Text(text, Modifier.padding(top = 20.dp, bottom = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
}

/** A whole line that can be ticked. */
@Composable
fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null)
        content()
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

/** A day, for example "22 December 2026". */
@Composable
fun dateOf(day: LocalDate): String = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag(stringResource(R.string.language))).format(day)

@Composable
fun MenuButton(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit, enabled: Boolean = true) {
    Box(Modifier.size(56.dp).clickable(enabled, onClick = onClick, role = Role.Button), contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(icon),
            contentDescription = stringResource(label),
            modifier = Modifier.size(24.dp),
            tint = if (enabled) LocalContentColor.current else MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

/** Takes the focus at once while it is empty. The search runs while typing, so the key on the keyboard only hides it. */
@Composable
fun SearchField(words: TextFieldState, focus: FocusRequester, label: String, modifier: Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    // With words already there, the list is what the user has come back for.
    LaunchedEffect(Unit) { if (words.text.isEmpty()) focus.requestFocus() }
    BasicTextField(
        state = words,
        modifier = modifier.focusRequester(focus).semantics { contentDescription = label },
        textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { keyboard?.hide() },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorator = { field ->
            Box(Modifier.padding(vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                if (words.text.isEmpty()) Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.bodyLarge)
                field()
            }
        },
    )
}
