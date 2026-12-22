package io.github.granuch.tomesmith.reader

import android.content.ContentResolver
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.pages
import kotlin.math.cbrt
import kotlin.math.roundToInt

/**
 * The brightness while reading. Levels go from 0 to 1 in even steps for the eye, which sees small
 * differences in the dark much better than in the light. [phone] tells the level of the phone.
 */
@Stable
class BrightnessControl(saved: Float?, private val phone: () -> Float, private val onChange: (Float?) -> Unit) {
    /** Null follows the phone. */
    var level by mutableStateOf(saved)
        private set

    var isSliding by mutableStateOf(false)
        private set

    private var start = 0f

    /** [by] is the distance from where the finger began, and null when it was lifted. */
    fun slide(by: Float?) {
        if (by == null) {
            isSliding = false
            onChange(level)
            return
        }
        if (!isSliding) start = level ?: phone()
        isSliding = true
        level = (start + by).coerceIn(0f, 1f)
    }

    fun followPhone(follow: Boolean) {
        level = if (follow) null else phone()
        onChange(level)
    }
}

/** Android counts light, not steps for the eye. At 0 some screens would go black. */
internal fun lightOf(level: Float): Float = (level * level * level).coerceIn(0.001f, 1f)

internal fun levelOf(light: Float): Float = cbrt(light.coerceIn(0f, 1f))

/** With automatic brightness this is only close to what the screen really shows. */
internal fun phoneBrightness(resolver: ContentResolver): Float =
    levelOf(Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f)

/** Applies to the reader only; the rest of the app and the phone keep their brightness. */
@Composable
internal fun ScreenBrightness(level: Float?) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, level) {
        window.attributes = window.attributes.apply {
            screenBrightness = level?.let(::lightOf) ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        onDispose { }
    }
    DisposableEffect(window) {
        onDispose {
            window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }
    }
}

/** Shown next to the finger while it slides. */
@Composable
internal fun BrightnessMeter(level: Float, modifier: Modifier) {
    Column(
        modifier.background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.small).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.width(6.dp).height(160.dp).background(MaterialTheme.colorScheme.pages), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(level).background(MaterialTheme.colorScheme.primary))
        }
        Text(stringResource(R.string.percent, (level * 100).roundToInt()), fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.brightness), style = MaterialTheme.typography.labelMedium)
    }
}
