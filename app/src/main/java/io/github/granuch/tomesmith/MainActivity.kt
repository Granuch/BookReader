package io.github.granuch.tomesmith

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.granuch.tomesmith.library.ImportViewModel
import io.github.granuch.tomesmith.reader.VolumeKeys
import io.github.granuch.tomesmith.ui.TomesmithTheme
import io.github.granuch.tomesmith.ui.MainScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        (application as TomesmithApp).container.backups.backUpIfDue()
    }

    override fun onStop() {
        super.onStop()
        (application as TomesmithApp).container.left()
    }

    val volumeKeys = VolumeKeys()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = volumeKeys.handle(event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = volumeKeys.handle(event) || super.onKeyUp(keyCode, event)

    private val imports by viewModels<ImportViewModel> {
        viewModelFactory { initializer { ImportViewModel(contentResolver, (application as TomesmithApp).container.ownBooks) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedFile(intent)?.let(imports::open)
    }

    /** The file that another app asks to open. Only content addresses carry a permission with them. */
    private fun sharedFile(intent: Intent): Uri? = when (intent.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else -> null
    }?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Changing the theme recreates the activity, so the system buttons always get a contrasting color.
        val clear = SystemBarStyle.auto(Color.Transparent.toArgb(), Color.Transparent.toArgb())
        enableEdgeToEdge(clear, clear)
        super.onCreate(savedInstanceState)
        window.isNavigationBarContrastEnforced = false
        val container = (application as TomesmithApp).container
        container.greeter.begin()
        // Android repeats the old intent when the app is started from the list of recent apps.
        val repeated = savedInstanceState != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        val file = if (repeated) null else sharedFile(intent)
        if (file != null) imports.open(file)
        lifecycleScope.launch {
            // The window keeps its plain background for the few milliseconds of this request.
            val lastBook = if (savedInstanceState == null && file == null) container.bookToOpen() else null
            setContent {
                TomesmithTheme { MainScreen(container, lastBook, imports) }
            }
        }
    }
}
