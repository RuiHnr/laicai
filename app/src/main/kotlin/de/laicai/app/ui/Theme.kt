package de.laicai.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.laicai.app.R

private val Ink = Color(0xFF111111)

/** Colors with a meaning of their own, next to the plain black and white of the rest. */
class LaicaiColors(
    /** The block with the month's number. */
    val block: Color,
    val blockTrack: Color,
    val blockMuted: Color,
    /** Money you still have, or got: as a filled tile, and as text. */
    val good: Color,
    val goodText: Color,
    val bad: Color,
    /** One color per position of a category's style. */
    val palette: List<Color>,
)

private val lightExtras = LaicaiColors(
    block = Ink, blockTrack = Color(0xFF3A3A3A), blockMuted = Color(0xFFE3C88F),
    good = Color(0xFF0B8A4B), goodText = Color(0xFF0A7A45), bad = Color(0xFFC62828),
    palette = listOf(
        0xFF00B894, 0xFF008A17, 0xFF7C8F35, 0xFFF2A600, 0xFFF47230, 0xFFEC4647,
        0xFFEE5F9C, 0xFF6A4CE2, 0xFF257DE0, 0xFF3AA8D8, 0xFF4B6A9B, 0xFF7B8290,
        0xFFB3344A, 0xFFC2570F, 0xFFA07400, 0xFF8D6E63, 0xFF2E8B57, 0xFF00858A,
        0xFF3F63C4, 0xFF7A52CC, 0xFFA64AC9, 0xFFFFD43B, 0xFFA8D64F, 0xFF7ED9A6,
        0xFF5FD9E0, 0xFF9CC9FF, 0xFFC5B3FF, 0xFFF3A8E0, 0xFFFFB59E, 0xFFD81B60,
    ).map(::Color),
)

private val darkExtras = LaicaiColors(
    block = Color(0xFF222225), blockTrack = Color(0xFF414146), blockMuted = Color(0xFFE3C88F),
    good = Color(0xFF0B8A4B), goodText = Color(0xFF4CC38A), bad = Color(0xFFD33B3B),
    palette = listOf(
        0xFF00A888, 0xFF0AAC23, 0xFF93A53F, 0xFFD28E05, 0xFFE76624, 0xFFEB6263,
        0xFFE24D8B, 0xFF9887EF, 0xFF338CED, 0xFF44A5D2, 0xFF7490C2, 0xFF9AA1AE,
        0xFFC94A60, 0xFFD4691F, 0xFFB58712, 0xFFA08074, 0xFF3BA06A, 0xFF0A9BA0,
        0xFF5479DA, 0xFF8F6BE0, 0xFFB863DA, 0xFFF2C832, 0xFF9DCB46, 0xFF70CB98,
        0xFF52CBD2, 0xFF8CBBF2, 0xFFB7A4F5, 0xFFE898D4, 0xFFF2A58D, 0xFFE63A78,
    ).map(::Color),
)

/** The palette's positions as a rainbow, for choosing. New colors go to the end of the palette, because positions are saved. */
val rainbow = listOf(12, 5, 28, 4, 13, 3, 14, 21, 2, 22, 1, 23, 16, 0, 17, 24, 9, 8, 25, 10, 18, 7, 26, 19, 20, 27, 6, 29, 15, 11)

val LocalLaicaiColors = staticCompositionLocalOf { lightExtras }

/** Black or white, whichever is easier to see on this color. */
fun Color.ink(): Color = if (luminance() > 0.3f) Ink else Color.White

private val light = lightColorScheme(
    primary = Ink, onPrimary = Color.White,
    primaryContainer = Ink, onPrimaryContainer = Color.White,
    secondary = Ink, onSecondary = Color.White,
    secondaryContainer = Ink, onSecondaryContainer = Color.White,
    tertiary = Ink, onTertiary = Color.White,
    background = Color.White, onBackground = Ink, surface = Color.White, onSurface = Ink,
    surfaceVariant = Color(0xFFF1F1F1), onSurfaceVariant = Color(0xFF5C5C5C),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF1F1F1), surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE4E4E4),
    outline = Color(0xFF8A8A8A), outlineVariant = Color(0xFFE4E4E4),
    inverseSurface = Color(0xFF2B2B2E), inverseOnSurface = Color.White, inversePrimary = Color(0xFFFFD34E),
    error = Color(0xFFC62828), onError = Color.White, errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF5F1512),
)

private val dark = darkColorScheme(
    primary = Color(0xFFF4F4F6), onPrimary = Ink,
    primaryContainer = Color(0xFFF4F4F6), onPrimaryContainer = Ink,
    secondary = Color(0xFFF4F4F6), onSecondary = Ink,
    secondaryContainer = Color(0xFFF4F4F6), onSecondaryContainer = Ink,
    tertiary = Color(0xFFF4F4F6), onTertiary = Ink,
    background = Color(0xFF101012), onBackground = Color(0xFFF4F4F6), surface = Color(0xFF101012), onSurface = Color(0xFFF4F4F6),
    surfaceVariant = Color(0xFF222225), onSurfaceVariant = Color(0xFFACACB2),
    surfaceContainerLowest = Color(0xFF0B0B0C), surfaceContainerLow = Color(0xFF1A1A1C),
    surfaceContainer = Color(0xFF222225), surfaceContainerHigh = Color(0xFF29292C), surfaceContainerHighest = Color(0xFF38383C),
    outline = Color(0xFF8A8A90), outlineVariant = Color(0xFF333337),
    inverseSurface = Color(0xFFE9E9EC), inverseOnSurface = Ink, inversePrimary = Color(0xFF6A4CE2),
    error = Color(0xFFFF8A80), onError = Ink, errorContainer = Color(0xFF6B2420), onErrorContainer = Color(0xFFF9DEDC),
)

@OptIn(ExperimentalTextApi::class)
internal val outfit = FontFamily(
    listOf(400, 500, 600, 700).map {
        Font(R.font.outfit, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
    },
)

private fun text(size: Int, line: Int, weight: Int) =
    TextStyle(fontFamily = outfit, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight), letterSpacing = 0.sp)

/** Few sizes, and none below 14, so nothing important is small. */
private val type = Typography(
    displayLarge = text(72, 80, 700), displayMedium = text(54, 62, 700), displaySmall = text(40, 48, 700),
    headlineLarge = text(32, 40, 600), headlineMedium = text(30, 38, 600), headlineSmall = text(24, 30, 600),
    titleLarge = text(24, 30, 600), titleMedium = text(20, 26, 600), titleSmall = text(16, 22, 600),
    bodyLarge = text(18, 24, 500), bodyMedium = text(16, 22, 400), bodySmall = text(15, 20, 400),
    labelLarge = text(17, 22, 600), labelMedium = text(15, 20, 600), labelSmall = text(14, 18, 500),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp), small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(28.dp),
)

/** For the home screen widgets, which are drawn outside of any screen. */
internal fun laicaiColors(darkMode: Boolean) = if (darkMode) darkExtras else lightExtras
internal fun laicaiScheme(darkMode: Boolean) = if (darkMode) dark else light

@Composable
fun LaicaiTheme(darkMode: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLaicaiColors provides laicaiColors(darkMode)) {
        MaterialTheme(colorScheme = laicaiScheme(darkMode), typography = type, shapes = shapes, content = content)
    }
