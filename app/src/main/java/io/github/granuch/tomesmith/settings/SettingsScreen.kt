package io.github.granuch.tomesmith.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.util.Log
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
import androidx.core.net.toUri
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.SectionTitle

@Composable
fun SettingsScreen(
    theme: AppTheme,
    folderName: String?,
    onTheme: (AppTheme) -> Unit,
    onChooseFolder: () -> Unit,
    onReceive: () -> Unit,
    contentPadding: PaddingValues,
    backup: @Composable () -> Unit,
    /** Null when there is no other reader to take the progress from. */
    transfer: (@Composable () -> Unit)?,
) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(contentPadding).padding(horizontal = 20.dp)) {
        ScreenHeader(stringResource(R.string.tab_settings))
        SectionTitle(stringResource(R.string.settings_theme))
        Column(Modifier.selectableGroup()) {
            for (option in AppTheme.entries) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(selected = option == theme, role = Role.RadioButton, onClick = { onTheme(option) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = option == theme, onClick = null)
                    Spacer(Modifier.width(14.dp))
                    Text(stringResource(option.label))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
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
        SectionTitle(stringResource(R.string.settings_about))
        About()
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun About() {
    val context = LocalContext.current
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    Text(stringResource(R.string.settings_version, version))
    Spacer(Modifier.height(6.dp))
    Text(stringResource(R.string.settings_license), color = MaterialTheme.colorScheme.onSurfaceVariant)
    val page = stringResource(R.string.project_page)
    Box(
        modifier = Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, "https://$page".toUri()))
            } catch (e: ActivityNotFoundException) {
                // The address itself is on the screen, so nothing is lost.
                Log.w("SettingsScreen", "There is no browser", e)
            }
        },
        contentAlignment = Alignment.CenterStart,
    ) { Text(page, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }
}

private val AppTheme.label: Int
    get() = when (this) {
        AppTheme.SYSTEM -> R.string.theme_system
        AppTheme.LIGHT -> R.string.theme_light
        AppTheme.DARK -> R.string.theme_dark
    }
