package io.github.granuch.tomesmith.settings

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.SectionTitle
import io.github.granuch.tomesmith.ui.browse

@Composable
fun SettingsScreen(
    theme: AppTheme,
    folderName: String?,
    onTheme: (AppTheme) -> Unit,
    onChooseFolder: () -> Unit,
    onReceive: () -> Unit,
    newest: VersionState,
    onCheckVersion: () -> Unit,
    onUpdate: (AppVersion) -> Unit,
    contentPadding: PaddingValues,
    backup: @Composable () -> Unit,
    catalog: @Composable () -> Unit,
    /** Null when there is no other reader to take the progress from. */
    transfer: (@Composable () -> Unit)?,
) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(contentPadding).padding(horizontal = 20.dp)) {
        ScreenHeader(stringResource(R.string.tab_settings))
        SectionTitle(stringResource(R.string.settings_theme))
        Column(Modifier.selectableGroup()) {
            for (option in AppTheme.entries) Choice(stringResource(option.label), option == theme) { onTheme(option) }
        }
        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        SectionTitle(stringResource(R.string.settings_language))
        Languages()
        Spacer(Modifier.height(24.dp))
        HorizontalDivider()
        SectionTitle(stringResource(R.string.settings_folder))
        Text(folderName ?: stringResource(R.string.settings_no_folder), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        ActionButton(stringResource(R.string.choose_folder), onChooseFolder)
        Spacer(Modifier.height(24.dp))
        HorizontalDivider()
        SectionTitle(stringResource(R.string.upload_title))
        Text(stringResource(R.string.upload_settings), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        ActionButton(stringResource(R.string.upload_begin), onReceive)
        Spacer(Modifier.height(24.dp))
        HorizontalDivider()
        SectionTitle(stringResource(R.string.settings_backup))
        backup()
        Spacer(Modifier.height(24.dp))
        HorizontalDivider()
        if (transfer != null) {
            SectionTitle(stringResource(R.string.settings_transfer))
            transfer()
            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
        }
        SectionTitle(stringResource(R.string.settings_catalog))
        catalog()
        Spacer(Modifier.height(24.dp))
        HorizontalDivider()
        SectionTitle(stringResource(R.string.settings_about))
        About(newest, onCheckVersion, onUpdate)
        Spacer(Modifier.height(20.dp))
    }
}

/**
 * Holds the place for more languages. All words of the app are in `strings.xml`: the next language is a translated
 * copy of that file and a line here, and only then a tap has something to change.
 */
@Composable
private fun Languages() {
    Column(Modifier.selectableGroup()) { Choice(stringResource(R.string.language_name), selected = true) { } }
    Text(stringResource(R.string.language_more), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Choice(name: String, selected: Boolean, onChoose: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = selected, role = Role.RadioButton, onClick = onChoose),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(14.dp))
        Text(name)
    }
}

@Composable
private fun About(newest: VersionState, onCheck: () -> Unit, onUpdate: (AppVersion) -> Unit) {
    val context = LocalContext.current
    val version = remember(context) { installedVersion(context) }
    Text(stringResource(R.string.settings_version, version))
    val answer = when (newest) {
        VersionState.Unknown -> null
        VersionState.Checking -> stringResource(R.string.please_wait)
        VersionState.Newest -> stringResource(R.string.version_newest)
        VersionState.Ahead -> stringResource(R.string.version_ahead)
        VersionState.Failed -> stringResource(R.string.version_failed)
        is VersionState.Newer -> stringResource(R.string.version_newer, newest.version.toString())
    }
    if (answer != null) Text(answer, Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(12.dp))
    if (newest is VersionState.Newer) {
        val openPage = { browse(context, LATEST_RELEASE) }
        // To Android a test build is another app, so a release would only come next to it.
        if (context.packageName == RELEASED_APP) {
            ActionButton(stringResource(R.string.version_update), { onUpdate(newest.version) })
            LinkText(stringResource(R.string.version_get), openPage)
        } else {
            Text(stringResource(R.string.version_test_build), Modifier.padding(bottom = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            ActionButton(stringResource(R.string.version_get), openPage)
        }
    } else {
        ActionButton(stringResource(R.string.version_check), onCheck, enabled = newest != VersionState.Checking)
    }
    Text(stringResource(R.string.version_about), Modifier.padding(top = 8.dp, bottom = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.settings_license), color = MaterialTheme.colorScheme.onSurfaceVariant)
    val page = stringResource(R.string.project_page)
    LinkText(page) { browse(context, "https://$page") }
}

@Composable
private fun LinkText(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) { Text(text, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }
}

/** The name of the published app for Android. A debug build has another one. */
private const val RELEASED_APP = "io.github.granuch.tomesmith"

fun installedVersion(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

private val AppTheme.label: Int
    get() = when (this) {
        AppTheme.SYSTEM -> R.string.theme_system
        AppTheme.LIGHT -> R.string.theme_light
        AppTheme.DARK -> R.string.theme_dark
    }
