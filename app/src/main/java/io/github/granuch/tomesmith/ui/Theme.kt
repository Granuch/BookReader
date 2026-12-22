package io.github.granuch.tomesmith.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.granuch.tomesmith.R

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
