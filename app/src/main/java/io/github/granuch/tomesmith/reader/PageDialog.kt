package io.github.granuch.tomesmith.reader

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange as Cursor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import io.github.granuch.tomesmith.R

/** The number of a page as it was typed, or null when a book with [count] pages has no such page. */
internal fun pageIn(typed: String, count: Int): Int? = typed.trim().toIntOrNull()?.takeIf { it in 1..count }

/** Asks for the number of a page, counted from 1. */
@Composable
internal fun PageDialog(page: Int, count: Int, onChoose: (Int) -> Unit, onClose: () -> Unit) {
    // The old number is selected, so that the first digit replaces it.
    val number = rememberTextFieldState(page.toString(), Cursor(0, page.toString().length))
    val chosen = pageIn(number.text.toString(), count)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton({ chosen?.let(onChoose) }, enabled = chosen != null) { Text(stringResource(R.string.go)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.go_to_page), style = MaterialTheme.typography.titleLarge) },
        text = {
            OutlinedTextField(
                state = number,
                modifier = Modifier.focusRequester(focus),
                label = { Text(stringResource(R.string.go_to_range, count)) },
                isError = chosen == null && number.text.isNotEmpty(),
                inputTransformation = InputTransformation.maxLength(6),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                onKeyboardAction = { chosen?.let(onChoose) },
                lineLimits = TextFieldLineLimits.SingleLine,
            )
        },
    )
}
