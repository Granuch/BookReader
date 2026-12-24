package io.github.granuch.tomesmith.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.ActionButton

/** Asks for the password of a PDF, every time that it is opened. */
@Composable
internal fun PasswordScreen(state: ReaderState.Locked, onPassword: (String) -> Unit, onBack: () -> Unit) {
    Column(
        // The page may be dark while the rest of the app is light.
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.password_title), style = MaterialTheme.typography.headlineMedium)
        if (!state.possible) {
            Text(stringResource(R.string.password_android), color = MaterialTheme.colorScheme.onSurfaceVariant)
            ActionButton(stringResource(R.string.back_to_library), onBack, Modifier.padding(top = 12.dp))
            return@Column
        }
        Text(stringResource(R.string.password_not_kept), color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Not saveable: Android would write it down together with the state of the screen.
        val password = remember { TextFieldState() }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        val open = { if (password.text.isNotEmpty() && !state.opening) onPassword(password.text.toString()) }
        OutlinedSecureTextField(
            state = password,
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            label = { Text(stringResource(R.string.password)) },
            supportingText = if (state.wrong) ({ Text(stringResource(R.string.password_wrong)) }) else null,
            isError = state.wrong,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            onKeyboardAction = { open() },
        )
        ActionButton(stringResource(R.string.password_open), open, Modifier.padding(top = 12.dp), enabled = !state.opening)
        TextButton(onBack) { Text(stringResource(R.string.back_to_library)) }
    }
}
