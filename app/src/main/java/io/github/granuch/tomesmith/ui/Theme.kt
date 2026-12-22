package io.github.granuch.tomesmith.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.settings.PageTheme

/** The few colors of the design. Every Material role is mapped to one of them. */
private class Palette(
    val background: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val onAccent: Color,
    val tint: Color,
    val pages: Color,
    val pageText: Color,
)

private val Light = Palette(
    background = Color(0xFFFFFFFF), ink = Color(0xFF1D222B), muted = Color(0xFF566074), line = Color(0xFFDDE2EB),
    accent = Color(0xFF1E48B4), onAccent = Color(0xFFFFFFFF), tint = Color(0xFFEDF1F9), pages = Color(0xFFC8CFDD),
    pageText = Color(0xFF1D222B),
)

private val Dark = Palette(
    background = Color(0xFF1B1E24), ink = Color(0xFFE1E5EC), muted = Color(0xFF9AA5B8), line = Color(0xFF30353F),
    accent = Color(0xFF8FB0FF), onAccent = Color(0xFF1B1E24), tint = Color(0xFF252A33), pages = Color(0xFF3C4350),
    pageText = Color(0xFFCDD2DB),
)

private val Paper = Palette(
    background = Color(0xFFF5EEDD), ink = Color(0xFF332B20), muted = Color(0xFF6E6352), line = Color(0xFFDFD4BC),
    accent = Color(0xFF2B4C93), onAccent = Color(0xFFFFFFFF), tint = Color(0xFFECE3CD), pages = Color(0xFFD3C7AC),
    pageText = Color(0xFF3A3226),
)

/** For screens that switch black pixels off completely. */
private val Black = Palette(
    background = Color(0xFF000000), ink = Color(0xFFD3D8E0), muted = Color(0xFF8892A3), line = Color(0xFF262B34),
    accent = Color(0xFF8FB0FF), onAccent = Color(0xFF000000), tint = Color(0xFF14171C), pages = Color(0xFF2E343F),
    pageText = Color(0xFFB4BAC4),
)

private fun ColorScheme.with(p: Palette) = copy(
    primary = p.accent, onPrimary = p.onAccent, primaryContainer = p.tint, onPrimaryContainer = p.ink, inversePrimary = p.accent,
    secondary = p.accent, onSecondary = p.onAccent, secondaryContainer = p.tint, onSecondaryContainer = p.ink,
    tertiary = p.accent, onTertiary = p.onAccent, tertiaryContainer = p.tint, onTertiaryContainer = p.ink,
    background = p.background, onBackground = p.ink, surface = p.background, onSurface = p.ink,
    surfaceVariant = p.tint, onSurfaceVariant = p.muted, surfaceTint = p.background,
    surfaceBright = p.background, surfaceDim = p.pages,
    surfaceContainerLowest = p.background, surfaceContainerLow = p.tint, surfaceContainer = p.tint,
    surfaceContainerHigh = p.tint, surfaceContainerHighest = p.tint,
    outline = p.muted, outlineVariant = p.line, inverseOnSurface = p.pageText,
)

private val LightColors = lightColorScheme().with(Light)
private val DarkColors = darkColorScheme().with(Dark)

private val PaperColors = lightColorScheme().with(Paper)
private val BlackColors = darkColorScheme().with(Black)

fun isDark(theme: PageTheme, appIsDark: Boolean): Boolean = when (theme) {
    PageTheme.APP -> appIsDark
    PageTheme.LIGHT, PageTheme.PAPER -> false
    PageTheme.GREY, PageTheme.BLACK -> true
}

fun pageColors(theme: PageTheme, appIsDark: Boolean): ColorScheme = when (theme) {
    PageTheme.APP -> if (appIsDark) DarkColors else LightColors
    PageTheme.LIGHT -> LightColors
    PageTheme.PAPER -> PaperColors
    PageTheme.GREY -> DarkColors
    PageTheme.BLACK -> BlackColors
}

/** The unread pages of a book in the library. */
val ColorScheme.pages: Color
    get() = surfaceDim

/** The text of a book: softer than the interface on a dark background. */
val ColorScheme.pageText: Color
    get() = inverseOnSurface

val InterfaceFont = FontFamily(
    Font(R.font.fira_sans_condensed_regular, FontWeight.Normal),
    Font(R.font.fira_sans_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.fira_sans_condensed_bold, FontWeight.Bold),
)

private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = InterfaceFont, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private val InterfaceTypography = Typography(
    displayLarge = style(40, 46, FontWeight.Bold), displayMedium = style(34, 40, FontWeight.Bold), displaySmall = style(30, 36, FontWeight.Bold),
    headlineLarge = style(28, 34, FontWeight.Bold), headlineMedium = style(26, 32, FontWeight.Bold), headlineSmall = style(24, 30, FontWeight.Bold),
    titleLarge = style(22, 27, FontWeight.Bold), titleMedium = style(18, 23, FontWeight.Bold), titleSmall = style(16, 19, FontWeight.Bold),
    bodyLarge = style(16, 22), bodyMedium = style(15, 20), bodySmall = style(14, 18),
    labelLarge = style(16, 20, FontWeight.SemiBold), labelMedium = style(14, 18), labelSmall = style(13, 16),
)

private val SmallCorners = Shapes(
    extraSmall = RoundedCornerShape(2.dp), small = RoundedCornerShape(4.dp), medium = RoundedCornerShape(4.dp),
    large = RoundedCornerShape(6.dp), extraLarge = RoundedCornerShape(8.dp),
)

/** Light or dark follows the configuration, where Android puts the theme chosen in the settings. */
@Composable
fun TomesmithTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        shapes = SmallCorners,
        typography = InterfaceTypography,
        content = content,
    )
}

/** The reader has colors of its own, together with everything around the page. */
@Composable
fun PageColors(theme: PageTheme, content: @Composable () -> Unit) {
    val colors = pageColors(theme, isSystemInDarkTheme())
    MaterialTheme(colors, MaterialTheme.shapes, MaterialTheme.typography) {
        // Text without a color of its own would keep the color of the app outside.
        CompositionLocalProvider(LocalContentColor provides colors.onBackground, content = content)
    }
}
