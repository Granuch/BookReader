package io.github.granuch.tomesmith.reader

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.book.ReadingDirection
import io.github.granuch.tomesmith.settings.PageRotation
import io.github.granuch.tomesmith.settings.PageTheme
import io.github.granuch.tomesmith.settings.TextFont
import io.github.granuch.tomesmith.settings.TextSettings
import io.github.granuch.tomesmith.ui.pageColors
import io.github.granuch.tomesmith.ui.pageText
import java.io.File

/** Everything about the look of the text. It covers only the lower part of the page, so every change is visible at once. */
@Composable
fun TextPanel(
    text: TextSettings,
    /** Whether the next page is on the left; null for a text, which turns as its language does. */
    rightToLeft: Boolean?,
    /** Whether the pages are those of a PDF, which may lose their margins and be scrolled. */
    isPdf: Boolean,
    onDirection: (ReadingDirection) -> Unit,
    ownFont: File?,
    @StringRes fontError: Int?,
    /** Whether changes are meant for this book only. */
    own: Boolean,
    onOwn: (Boolean) -> Unit,
    onChange: ((TextSettings) -> TextSettings) -> Unit,
    onChooseFont: () -> Unit,
    brightness: BrightnessControl,
    modifier: Modifier = Modifier,
) {
    // The letters of finished pages cannot be changed.
    val hasText = rightToLeft == null
    Column(
        modifier
            .fillMaxWidth()
            .then(if (hasText) Modifier.fillMaxHeight(0.52f) else Modifier)
            .background(MaterialTheme.colorScheme.background)
            // Taps between the controls must not reach the page underneath.
            .clickable(interactionSource = null, indication = null, onClick = {}),
    ) {
        HorizontalDivider()
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(vertical = 14.dp),
        ) {
            Themes(text.theme) { chosen -> onChange { it.copy(theme = chosen) } }
            Spacer(Modifier.height(10.dp))
            if (hasText) Fonts(text, ownFont, onChange, onChooseFont)
            if (hasText && fontError != null) {
                Text(stringResource(fontError), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(6.dp))
                Toggle(R.string.text_own, own, onOwn)
                if (hasText) {
                    Stepper(R.string.text_size, text.size.toString(), text.size, TextSettings.SIZES) { step -> onChange { it.copy(size = it.size + step) } }
                    Stepper(R.string.text_lines, "%.1f".format(text.lineHeight / 100f), text.lineHeight, TextSettings.LINE_HEIGHTS) { step ->
                        onChange { it.copy(lineHeight = it.lineHeight + 10 * step) }
                    }
                    Stepper(R.string.text_margins, text.margin.toString(), text.margin, TextSettings.MARGINS) { step -> onChange { it.copy(margin = it.margin + 4 * step) } }
                    Stepper(R.string.text_paragraph_gap, "%.1f".format(text.paragraphGap / 100f), text.paragraphGap, TextSettings.PARAGRAPH_GAPS) { step ->
                        onChange { it.copy(paragraphGap = it.paragraphGap + 10 * step) }
                    }
                    Stepper(R.string.text_indent, "%.1f".format(text.indent / 100f), text.indent, TextSettings.INDENTS) { step -> onChange { it.copy(indent = it.indent + 50 * step) } }
                    Stepper(R.string.text_thickness, text.thickness.toString(), text.thickness, TextSettings.THICKNESSES) { step -> onChange { it.copy(thickness = it.thickness + step) } }
                    Stepper(R.string.text_letter_spacing, text.letterSpacing.toString(), text.letterSpacing, TextSettings.LETTER_SPACINGS) { step ->
                        onChange { it.copy(letterSpacing = it.letterSpacing + step) }
                    }
                    Toggle(R.string.text_justify, text.justify) { on -> onChange { it.copy(justify = on) } }
                    Toggle(R.string.text_hyphens, text.hyphens) { on -> onChange { it.copy(hyphens = on) } }
                    Toggle(R.string.text_scroll, text.scroll) { on -> onChange { it.copy(scroll = on) } }
                }
                if (isPdf) {
                    Toggle(R.string.text_crop_margins, text.cropMargins) { on -> onChange { it.copy(cropMargins = on) } }
                    Toggle(R.string.text_scroll_pages, text.scrollPages) { on -> onChange { it.copy(scrollPages = on) } }
                }
                rightToLeft?.let { on -> Toggle(R.string.text_right_to_left, on) { onDirection(if (it) ReadingDirection.RIGHT_TO_LEFT else ReadingDirection.LEFT_TO_RIGHT) } }
                Toggle(R.string.text_animation, text.animation) { on -> onChange { it.copy(animation = on) } }
                Toggle(R.string.text_volume_keys, text.volumeKeys) { on -> onChange { it.copy(volumeKeys = on) } }
                val sideways = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                Toggle(if (sideways) R.string.text_hold_sideways else R.string.text_hold_upright, text.rotation != PageRotation.PHONE) { on ->
                    onChange { it.copy(rotation = if (!on) PageRotation.PHONE else if (sideways) PageRotation.SIDEWAYS else PageRotation.UPRIGHT) }
                }
                Stepper(R.string.text_warmth, text.warmth.toString(), text.warmth, TextSettings.WARMTHS) { step -> onChange { it.copy(warmth = it.warmth + step) } }
                Toggle(R.string.brightness_phone, brightness.level == null, brightness::followPhone)
                Text(
                    text = stringResource(R.string.brightness_hint),
                    modifier = Modifier.padding(bottom = 10.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun Themes(current: PageTheme, onChoose: (PageTheme) -> Unit) {
    val appIsDark = isSystemInDarkTheme()
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (theme in PageTheme.entries) {
            val colors = pageColors(theme, appIsDark)
            val selected = theme == current
            Column(
                modifier = Modifier.weight(1f).selectable(selected, role = Role.RadioButton, onClick = { onChoose(theme) }),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .background(colors.background, MaterialTheme.shapes.small)
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            shape = MaterialTheme.shapes.small,
                        ),
                    contentAlignment = Alignment.Center,
                ) { Text(stringResource(R.string.text_sample), color = colors.pageText, fontFamily = FontFamily.Serif, fontSize = 18.sp) }
                Text(
                    text = stringResource(theme.label),
                    modifier = Modifier.padding(top = 4.dp),
                    fontWeight = if (selected) FontWeight.Bold else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun Fonts(text: TextSettings, ownFont: File?, onChange: ((TextSettings) -> TextSettings) -> Unit, onChooseFont: () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp).selectableGroup()) {
        for (font in TextFont.entries) {
            if (font == TextFont.OWN && ownFont == null) continue
            val family = fontFamily(font, ownFont)
            val selected = font == text.font
            val line = MaterialTheme.colorScheme.primary
            Box(
                modifier = Modifier
                    .height(48.dp)
                    .selectable(selected, role = Role.RadioButton, onClick = { onChange { it.copy(font = font) } })
                    .drawBehind { if (selected) drawRect(line, Offset(10.dp.toPx(), size.height - 3.dp.toPx()), Size(size.width - 20.dp.toPx(), 3.dp.toPx())) }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (font == TextFont.OWN) text.ownFont?.title.orEmpty() else font.title,
                    modifier = Modifier.widthIn(max = 180.dp),
                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = family,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(Modifier.height(48.dp).clickable(onClick = onChooseFont).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(if (ownFont == null) R.string.font_add else R.string.font_replace),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** The font of the text for use outside the page. */
@Composable
internal fun fontFamily(font: TextFont, ownFont: File?): FontFamily {
    val assets = LocalContext.current.assets
    return remember(font, ownFont) {
        when {
            font.regular != null -> FontFamily(Font("fonts/${font.regular}", assets))
            font == TextFont.OWN && ownFont != null -> FontFamily(Font(ownFont))
            else -> FontFamily.Serif
        }
    }
}

@Composable
private fun Stepper(@StringRes label: Int, shown: String, value: Int, range: IntRange, onStep: (Int) -> Unit) {
    val name = stringResource(label)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f))
        StepButton(R.drawable.ic_minus, stringResource(R.string.less, name), value > range.first) { onStep(-1) }
        Text(shown, Modifier.width(44.dp), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        StepButton(R.drawable.ic_plus, stringResource(R.string.more, name), value < range.last) { onStep(1) }
    }
}

@Composable
private fun StepButton(@DrawableRes icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clickable(enabled, onClick = onClick, role = Role.Button), contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            modifier = Modifier.size(22.dp),
            tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

@Composable
private fun Toggle(@StringRes label: Int, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = null)
    }
}

private val PageTheme.label: Int
    get() = when (this) {
        PageTheme.APP -> R.string.page_app
        PageTheme.LIGHT -> R.string.page_light
        PageTheme.PAPER -> R.string.page_paper
        PageTheme.GREY -> R.string.page_grey
        PageTheme.BLACK -> R.string.page_black
    }
