package io.github.granuch.tomesmith

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.lifecycleScope
import io.github.granuch.tomesmith.ui.TomesmithTheme
import io.github.granuch.tomesmith.ui.MainScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        (application as TomesmithApp).container.backups.backUpIfDue()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Changing the theme recreates the activity, so the system buttons always get a contrasting color.
        val clear = SystemBarStyle.auto(Color.Transparent.toArgb(), Color.Transparent.toArgb())
        enableEdgeToEdge(clear, clear)
        super.onCreate(savedInstanceState)
        window.isNavigationBarContrastEnforced = false
        val container = (application as TomesmithApp).container
        lifecycleScope.launch {
            // The window keeps its plain background for the few milliseconds of this request.
            val lastBook = if (savedInstanceState == null) container.reading.lastBook() else null
            setContent {
                TomesmithTheme { MainScreen(container, lastBook) }
            }
        }
    }
}
