package io.github.granuch.tomesmith.reader

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.ResolveInfoFlags
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.granuch.tomesmith.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An app on the phone that takes words. [id] is the same every time. */
class LookUpApp(val id: String, val name: String, val icon: ImageBitmap, val intent: Intent)

/** Dictionaries and translators that are installed; [last] was used before and comes first. */
private fun lookUpApps(context: Context, words: String, last: String?): List<LookUpApp> {
    val manager = context.packageManager
    // In the order in which they are preferred: an app that knows several of them appears once.
    val requests = listOf(
        Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(Intent.EXTRA_PROCESS_TEXT, words).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true),
        Intent(Intent.ACTION_DEFINE).putExtra(Intent.EXTRA_TEXT, words),
        Intent(Intent.ACTION_TRANSLATE).putExtra(Intent.EXTRA_TEXT, words),
        Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, words),
    )
    val known = HashSet<String>()
    return requests.flatMap { request ->
        manager.queryIntentActivities(request, ResolveInfoFlags.of(0)).map { it.activityInfo }
            .filter { it.exported && it.packageName != context.packageName && it.packageName !in known }
            .map {
                val component = ComponentName(it.packageName, it.name)
                LookUpApp(component.flattenToString(), it.loadLabel(manager).toString(), it.loadIcon(manager).toBitmap(ICON, ICON).asImageBitmap(), Intent(request).setComponent(component))
            }
            .also { apps -> apps.mapTo(known) { it.intent.component!!.packageName } }
    }.sortedBy { it.id != last }
}

private const val ICON = 96

@Composable
internal fun LookUpPanel(words: String, last: String?, onUsed: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val apps by produceState<List<LookUpApp>?>(null, words) { value = withContext(Dispatchers.Default) { lookUpApps(context, words, last) } }
    BottomPanel(stringResource(R.string.look_up_in), onClose) {
        Text(stringResource(R.string.look_up_in), Modifier.padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall)
        if (apps?.isEmpty() == true) Text(stringResource(R.string.look_up_nothing), Modifier.padding(start = 24.dp, top = 6.dp, end = 24.dp, bottom = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f, fill = false).padding(bottom = 8.dp)) {
            items(apps.orEmpty(), key = { it.id }) { app ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) {
                            try {
                                context.startActivity(app.intent)
                                onUsed(app.id)
                                onClose()
                            } catch (e: ActivityNotFoundException) {
                                failed(context, e)
                            } catch (e: SecurityException) {
                                failed(context, e)
                            }
                        }
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(app.icon, null, Modifier.size(32.dp))
                    Text(app.name)
                }
            }
        }
    }
}

private fun failed(context: Context, reason: Exception) {
    Log.w("LookUpPanel", "The app did not open", reason)
    Toast.makeText(context, R.string.app_did_not_open, Toast.LENGTH_LONG).show()
}
