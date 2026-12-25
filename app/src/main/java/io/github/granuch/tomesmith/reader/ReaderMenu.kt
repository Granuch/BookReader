package io.github.granuch.tomesmith.reader

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.MenuButton
import kotlin.math.roundToInt

@Composable
internal fun Menu(title: String, bookmarked: Boolean, onBookmark: () -> Unit, onSearch: (() -> Unit)?, onText: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        Row(
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MenuButton(R.drawable.ic_back, R.string.back_to_library, onBack)
            Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            if (onSearch != null) MenuButton(R.drawable.ic_search, R.string.search, onSearch)
            MenuButton(if (bookmarked) R.drawable.ic_bookmark_set else R.drawable.ic_bookmark, if (bookmarked) R.string.bookmark_remove else R.string.bookmark_add, onBookmark)
            MenuButton(R.drawable.ic_text, R.string.text_settings, onText)
        }
        HorizontalDivider()
    }
}

/** Where the reader is, and all the ways to go somewhere else. */
@Composable
internal fun MenuBottom(
    state: ReaderState.Ready,
    place: Place,
    /** The page of a text, once some of its pages were counted. */
    number: PageNumber?,
    rightToLeft: Boolean,
    onJump: (Int) -> Unit,
    onJumpBack: () -> Unit,
    onJumpForward: () -> Unit,
    onContents: () -> Unit,
    onNotes: () -> Unit,
    /** From now on the pages turn by themselves. */
    onAuto: () -> Unit,
    /** Asks for the number of a page. Only the pages of a PDF and a comic have numbers that never change. */
    onPage: () -> Unit,
    modifier: Modifier,
) {
    val content = state.book.content
    // The percentage under the finger while the slider is being moved.
    var chosen by remember { mutableStateOf<Int?>(null) }
    val offset = chosen?.let { offsetAt(it, content.length) } ?: place.offset
    val percent = chosen ?: percentAt(place, content.length)
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            // Taps between the controls must not turn the page underneath.
            .clickable(interactionSource = null, indication = null, onClick = {}),
    ) {
        HorizontalDivider()
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            Row(Modifier.fillMaxWidth().padding(end = 20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    val before = chapterBefore(content.chapters, place)
                    val after = chapterAfter(content.chapters, place, content.length)
                    // The next chapter is on the side where the next page is.
                    if (content.chapters.isEmpty()) {
                        Spacer(Modifier.width(20.dp))
                    } else if (rightToLeft) {
                        ChapterButton(R.drawable.ic_earlier, R.string.chapter_next, after, onJump)
                    } else {
                        ChapterButton(R.drawable.ic_earlier, R.string.chapter_previous, before, onJump)
                    }
                    Text(
                        text = content.chapters.getOrNull(chapterAt(content.chapters, offset))?.title.orEmpty(),
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (content.chapters.isNotEmpty()) {
                        if (rightToLeft) ChapterButton(R.drawable.ic_later, R.string.chapter_previous, before, onJump) else ChapterButton(R.drawable.ic_later, R.string.chapter_next, after, onJump)
                    }
                }
                if (state.book.pages != null) {
                    Text(
                        text = stringResource(R.string.page_of, offset + 1, content.length),
                        modifier = Modifier.clickable(onClickLabel = stringResource(R.string.go_to_page), onClick = onPage, role = Role.Button).padding(horizontal = 4.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (number != null) {
                    // Which page it will be is known only when it is there.
                    val there = chosen?.let { number.copy(page = (offset.toLong() * number.of / content.length).toInt() + 1, exact = false) } ?: number
                    Text(
                        text = stringResource(if (there.exact) R.string.page_short else if (chosen != null) R.string.page_short_near else R.string.page_short_guessed, there.page, there.of),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(stringResource(R.string.percent, percent), fontWeight = FontWeight.Bold)
            }
            PlaceSlider(
                state = state,
                offset = if (percent == 100) content.length else offset,
                percent = percent,
                rightToLeft = rightToLeft,
                onMove = { chosen = it },
                onChoose = {
                    chosen?.let { onJump(offsetAt(it, content.length)) }
                    chosen = null
                },
            )
            if (place.returnTo != null || place.forwardTo != null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.SpaceBetween) {
                    if (place.returnTo != null) JumpButton(R.string.back_to_percent, percentOf(place.returnTo, content.length), onJumpBack) else Spacer(Modifier)
                    if (place.forwardTo != null) JumpButton(R.string.forward_to_percent, percentOf(place.forwardTo, content.length), onJumpForward)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                PanelButton(R.drawable.ic_contents, R.string.contents, onContents)
                PanelButton(R.drawable.ic_quote, R.string.notes, onNotes)
                PanelButton(R.drawable.ic_auto, R.string.auto, onAuto)
            }
        }
    }
}

/** Leads to the beginning of a chapter at [start]; null when there is no such chapter. */
@Composable
private fun ChapterButton(@DrawableRes icon: Int, @StringRes label: Int, start: Int?, onJump: (Int) -> Unit) =
    MenuButton(icon, label, { start?.let(onJump) }, enabled = start != null)

@Composable
private fun JumpButton(@StringRes label: Int, percent: Int, onClick: () -> Unit) {
    Box(Modifier.height(48.dp).clickable(onClick = onClick, role = Role.Button).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(label, percent), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun PanelButton(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier.height(48.dp).clickable(onClick = onClick, role = Role.Button).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, Modifier.size(22.dp))
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaceSlider(state: ReaderState.Ready, offset: Int, percent: Int, rightToLeft: Boolean, onMove: (Int) -> Unit, onChoose: () -> Unit) {
    val label = stringResource(R.string.place_in_book)
    // Whole percents.
    val slider = remember { SliderState(percent.toFloat(), steps = 99, trackRange = 0f..100f) }
    LaunchedEffect(percent) { slider.value = percent.toFloat() }
    CompositionLocalProvider(LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Slider(
            state = slider,
            onValueChange = {
                slider.value = it
                onMove(it.roundToInt())
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).semantics { contentDescription = label },
            onValueChangeFinished = onChoose,
            thumb = { Box(Modifier.size(width = 4.dp, height = 24.dp).background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraSmall)) },
            track = { ChapterBar(state, offset, rightToLeft) },
        )
    }
}
