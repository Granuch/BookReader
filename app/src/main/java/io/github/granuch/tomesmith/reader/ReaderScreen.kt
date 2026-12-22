package io.github.granuch.tomesmith.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.settings.TextSettings
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.PageColors
import io.github.granuch.tomesmith.ui.isDark
import io.github.granuch.tomesmith.ui.message
import io.github.granuch.tomesmith.ui.pageText
import io.github.granuch.tomesmith.ui.pages
import java.util.Date
import kotlinx.coroutines.delay

/** What is shown over the page. */
private enum class Overlay { NONE, MENU, TEXT }

/** How long the screen stays on without a page turn. After that the phone's own timeout applies. */
private const val SCREEN_ON_MS = 5 * 60_000L

@Composable
fun ReaderScreen(
    state: ReaderState,
    page: Page?,
    text: TextSettings,
    @StringRes fontError: Int?,
    fonts: FontStore,
    startOffset: () -> Int,
    onPage: (Page, Boolean) -> Unit,
    onFailure: () -> Unit,
    onText: ((TextSettings) -> TextSettings) -> Unit,
    onChooseFont: () -> Unit,
    onBack: () -> Unit,
) = PageColors(text.theme) {
    when (state) {
        ReaderState.Loading -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        is ReaderState.Failed -> Failure(state, onBack)
        is ReaderState.Ready -> OpenedBook(state, page, text, fontError, fonts, startOffset, onPage, onFailure, onText, onChooseFont, onBack)
    }
}

@Composable
private fun Failure(state: ReaderState.Failed, onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.open_failed), style = MaterialTheme.typography.headlineMedium)
        val reason = when {
            state.error != null -> state.error.message
            state.engine -> R.string.open_failed_engine
            state.changed -> R.string.open_failed_changed
            else -> R.string.open_failed_file
        }
        Text(stringResource(reason), color = MaterialTheme.colorScheme.onSurfaceVariant)
        ActionButton(stringResource(R.string.back_to_library), onBack, Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun OpenedBook(
    state: ReaderState.Ready,
    page: Page?,
    text: TextSettings,
    @StringRes fontError: Int?,
    fonts: FontStore,
    startOffset: () -> Int,
    onPage: (Page, Boolean) -> Unit,
    onFailure: () -> Unit,
    onText: ((TextSettings) -> TextSettings) -> Unit,
    onChooseFont: () -> Unit,
    onBack: () -> Unit,
) {
    var overlay by rememberSaveable { mutableStateOf(Overlay.NONE) }
    BackHandler(enabled = overlay == Overlay.TEXT) { overlay = Overlay.NONE }
    FullScreen(barsVisible = overlay == Overlay.MENU, darkPage = isDark(text.theme, isSystemInDarkTheme()))
    KeepScreenOn(page)
    val colors = MaterialTheme.colorScheme
    val style = PageStyle(css(colors.pageText), css(colors.background), css(colors.primary), text)
    val latestOnPage by rememberUpdatedState(onPage)
    val latestOnFailure by rememberUpdatedState(onFailure)
    Box(Modifier.fillMaxSize().background(colors.background)) {
        // Only the camera cutout moves the text. The system bars appear over it, so that opening the
        // menu does not lay out the pages again.
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            ClockAndBattery()
            AndroidView(
                factory = { context ->
                    BookPagerView(context).apply {
                        this.onPage = { shown, turned -> latestOnPage(shown, turned) }
                        this.onFailure = { latestOnFailure() }
                        this.fonts = fonts::open
                        open(state.book, style, startOffset())
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onRelease = BookPagerView::release,
                update = {
                    it.onCenterTap = { overlay = if (overlay == Overlay.NONE) Overlay.MENU else Overlay.NONE }
                    it.restyle(style)
                },
            )
            Progress(state, page)
        }
        when (overlay) {
            Overlay.NONE -> Unit
            Overlay.MENU -> {
                Menu(state.book.title, onText = { overlay = Overlay.TEXT }, onBack)
                MenuBottom(state, page, Modifier.align(Alignment.BottomCenter))
            }
            Overlay.TEXT -> {
                val ownFont = remember(text.ownFont) { text.ownFont?.let { fonts.ownFile(it.file) } }
                TextPanel(text, ownFont, fontError, onText, onChooseFont, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@Composable
private fun Menu(title: String, onText: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        Row(
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MenuButton(R.drawable.ic_back, R.string.back_to_library, onBack)
            Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            MenuButton(R.drawable.ic_text, R.string.text_settings, onText)
        }
        HorizontalDivider()
    }
}

@Composable
private fun MenuButton(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) {
    Box(Modifier.size(56.dp).clickable(onClick = onClick, role = Role.Button), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(24.dp))
    }
}

/** The system buttons would cover the progress, so the open menu shows it once more above them. */
@Composable
private fun MenuBottom(state: ReaderState.Ready, page: Page?, modifier: Modifier) {
    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        HorizontalDivider()
        Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            Progress(state, page)
        }
    }
}

/** A thin line at the top, on both sides of a camera that may be in the middle. */
@Composable
private fun ClockAndBattery() {
    val context = LocalContext.current
    var time by remember { mutableStateOf("") }
    var battery by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(context) {
        fun readTime() {
            time = DateFormat.getTimeFormat(context).format(Date())
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != Intent.ACTION_BATTERY_CHANGED) return readTime()
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 0)
                battery = if (level >= 0 && scale > 0) level * 100 / scale else null
            }
        }
        readTime()
        val events = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        context.registerReceiver(receiver, events)
        onDispose { context.unregisterReceiver(receiver) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(time, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        battery?.let {
            Text(stringResource(R.string.battery, it), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** The bar is divided into chapters, so it shows both the place in the book and in the chapter. */
@Composable
private fun Progress(state: ReaderState.Ready, page: Page?) {
    val length = state.book.content.length
    val read = MaterialTheme.colorScheme.primary
    val unread = MaterialTheme.colorScheme.pages
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 14.dp)) {
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val gap = if (state.segments.size > 30) 1.dp.toPx() else 2.dp.toPx()
            val shown = if (page == null) 0f else size.width * (if (page.end >= length) 1f else page.start.toFloat() / length)
            state.segments.forEachIndexed { i, start ->
                val left = size.width * start / length
                val right = if (i == state.segments.lastIndex) size.width else size.width * state.segments[i + 1] / length - gap
                if (right <= left) return@forEachIndexed
                drawRect(unread, Offset(left, 0f), Size(right - left, size.height))
                if (shown > left) drawRect(read, Offset(left, 0f), Size(minOf(shown, right) - left, size.height))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val chapter = page?.let { segmentAt(state.segments, it.start) + 1 }
            val style = MaterialTheme.typography.labelMedium
            // The empty text keeps the height while the first page is not there yet.
            Text(
                text = if (chapter == null || state.segments.size < 2) "" else stringResource(R.string.chapter_of, chapter, state.segments.size),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = style,
            )
            Text(if (page == null) "" else stringResource(R.string.percent, percentAt(page, length)), fontWeight = FontWeight.Bold, style = style)
        }
    }
}

@Composable
private fun FullScreen(barsVisible: Boolean, darkPage: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    DisposableEffect(controller, barsVisible) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (barsVisible) controller.show(WindowInsetsCompat.Type.systemBars()) else controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { }
    }
    DisposableEffect(controller) {
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
    // The page may be dark while the rest of the app is light, and the other way round.
    DisposableEffect(controller, darkPage) {
        val before = controller.isAppearanceLightStatusBars
        controller.isAppearanceLightStatusBars = !darkPage
        controller.isAppearanceLightNavigationBars = !darkPage
        onDispose {
            controller.isAppearanceLightStatusBars = before
            controller.isAppearanceLightNavigationBars = before
        }
    }
}

/** Reading a page can take longer than the screen timeout of the phone. */
@Composable
private fun KeepScreenOn(page: Page?) {
    val view = LocalView.current
    LaunchedEffect(view, page) {
        view.keepScreenOn = true
        delay(SCREEN_ON_MS)
        view.keepScreenOn = false
    }
    DisposableEffect(view) {
        onDispose { view.keepScreenOn = false }
    }
}

private fun css(color: Color): String = "#%06x".format(color.toArgb() and 0xFFFFFF)
