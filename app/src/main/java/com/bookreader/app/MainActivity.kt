package com.bookreader.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.bookreader.app.ui.BookReaderTheme
import com.bookreader.app.ui.MainScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Changing the theme recreates the activity, so the system buttons always get a contrasting color.
        val clear = SystemBarStyle.auto(Color.Transparent.toArgb(), Color.Transparent.toArgb())
        enableEdgeToEdge(clear, clear)
        super.onCreate(savedInstanceState)
        window.isNavigationBarContrastEnforced = false
        val container = (application as BookReaderApp).container
        setContent {
            BookReaderTheme { MainScreen(container) }
        }
    }
}
