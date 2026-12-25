package io.github.granuch.tomesmith.reader

import android.content.pm.ActivityInfo
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import io.github.granuch.tomesmith.settings.PageRotation

/** Holds the screen as [rotation] says while a book is open. Tablets may ignore it. */
@Composable
internal fun HoldRotation(rotation: PageRotation) {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity, rotation) {
        activity.requestedOrientation = when (rotation) {
            PageRotation.PHONE -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            PageRotation.UPRIGHT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            // Either of the two sides.
            PageRotation.SIDEWAYS -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose { }
    }
    DisposableEffect(activity) {
        onDispose {
            // Turning the screen makes the activity anew. Letting go of it then would turn it back again and again.
            if (!activity.isChangingConfigurations) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}
