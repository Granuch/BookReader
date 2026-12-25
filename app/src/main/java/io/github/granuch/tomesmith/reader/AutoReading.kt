package io.github.granuch.tomesmith.reader

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.stats.Speed
import io.github.granuch.tomesmith.ui.MenuButton
import kotlinx.coroutines.delay

/** In percent of the speed that the reader has by themselves. */
internal val AUTO_SPEEDS = 50..200

/** For somebody whose speed is not known yet: about 180 words, or half a page of a PDF, in a minute. */
private val USUAL_TEXT = Speed(1_100.0)
private val USUAL_PAGES = Speed(0.5)

internal fun autoSpeed(own: Speed?, percent: Int, pages: Boolean): Speed =
    Speed((own ?: if (pages) USUAL_PAGES else USUAL_TEXT).perMinute * percent / 100)

/** How long a page stays. A picture alone, or a last line, needs a moment as well. */
internal fun timeOn(page: Page, speed: Speed): Long = speed.timeFor(page.end - page.start).coerceIn(4_000, 10 * 60_000)

/** Whoever has not touched anything for so long has probably fallen asleep, and the pages would count as read. */
private const val ASLEEP_AFTER_MS = 30 * 60_000L

/** How often a text that moves all the time tells where it is. */
private const val TELL_AFTER_NS = 3_000_000_000L

/**
 * Turns the pages, or moves the text, by itself. It is always begun with the speed [own] that the reader has at that
 * moment, and [percent] is never kept: the pages it turns are a part of the statistics, so a speed that was
 * kept as a share of the own one would drive itself up from day to day.
 */
@Composable
internal fun AutoReading(pager: Pager?, page: Page?, own: Speed?, percent: Int, pages: Boolean, onStop: () -> Unit) {
    val start = remember { own }
    val speed = autoSpeed(start, percent, pages)
    val stop by rememberUpdatedState(onStop)
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { stop() }
    LaunchedEffect(percent) {
        delay(ASLEEP_AFTER_MS)
        stop()
    }
    if (pager == null || page == null) return
    if (pager.canFlow) {
        val now by rememberUpdatedState(page)
        LaunchedEffect(pager, percent) {
            var last = withFrameNanos { it }
            var told = last
            while (true) {
                val frame = withFrameNanos { it }
                // After a pause of the phone the text goes on from where it was.
                val seconds = (frame - last).coerceAtMost(100_000_000) / 1e9f
                last = frame
                if (!pager.flow(pager.flowHeight / (timeOn(now, speed) / 1000f) * seconds)) break
                if (frame - told > TELL_AFTER_NS) {
                    told = frame
                    pager.tellPlace()
                }
            }
            // The last screen has arrived, but nobody has read it yet.
            pager.tellPlace()
            delay(timeOn(now, speed))
            pager.turn(1)
        }
    } else {
        // Turning may only show the rest of an enlarged page, and then the page stays the same.
        var turns by remember(page) { mutableIntStateOf(0) }
        val since = remember(page, turns) { SystemClock.uptimeMillis() }
        LaunchedEffect(pager, page, turns, percent) {
            delay(timeOn(page, speed) - (SystemClock.uptimeMillis() - since))
            pager.turn(1)
            turns++
        }
    }
}

/** Takes the place of the progress line while the pages turn by themselves. */
@Composable
internal fun AutoBar(percent: Int, onPercent: (Int) -> Unit, onStop: () -> Unit, modifier: Modifier) {
    Row(modifier.background(MaterialTheme.colorScheme.surfaceContainer), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (percent == 100) stringResource(R.string.auto_own) else stringResource(R.string.auto_percent, percent),
            modifier = Modifier.weight(1f).padding(start = 20.dp),
            style = MaterialTheme.typography.labelLarge,
        )
        MenuButton(R.drawable.ic_minus, R.string.auto_slower, { onPercent(percent - 10) }, enabled = percent > AUTO_SPEEDS.first)
        MenuButton(R.drawable.ic_plus, R.string.auto_faster, { onPercent(percent + 10) }, enabled = percent < AUTO_SPEEDS.last)
        MenuButton(R.drawable.ic_close, R.string.auto_stop, onStop)
    }
}
