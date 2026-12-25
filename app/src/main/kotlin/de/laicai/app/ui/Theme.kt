package de.laicai.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val light = lightColorScheme(
    primary = Color(0xFF0F5C4C), onPrimary = Color.White,
    primaryContainer = Color(0xFFCFE9DF), onPrimaryContainer = Color(0xFF06382D),
    secondary = Color(0xFF4A635B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDEAE4), onSecondaryContainer = Color(0xFF17302A),
    tertiary = Color(0xFF8A5A00), onTertiary = Color.White,
    background = Color(0xFFF7F9F7), onBackground = Color(0xFF17201D),
    surface = Color(0xFFF7F9F7), onSurface = Color(0xFF17201D),
    surfaceVariant = Color(0xFFE3EAE6), onSurfaceVariant = Color(0xFF50605A),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFEFF3F0), surfaceContainerHigh = Color(0xFFE9EEEB), surfaceContainerHighest = Color(0xFFE3EAE6),
    outline = Color(0xFF7A8983), outlineVariant = Color(0xFFD0D9D4),
    error = Color(0xFFB3261E), onError = Color.White, errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF5F1512),
)

private val dark = darkColorScheme(
    primary = Color(0xFF7CCDB5), onPrimary = Color(0xFF00382C),
    primaryContainer = Color(0xFF14493D), onPrimaryContainer = Color(0xFFC5EBDD),
    secondary = Color(0xFFB0CCC1), onSecondary = Color(0xFF1C352D),
    secondaryContainer = Color(0xFF2B4039), onSecondaryContainer = Color(0xFFD2E6DD),
    tertiary = Color(0xFFF0BE6D), onTertiary = Color(0xFF452B00),
    background = Color(0xFF101614), onBackground = Color(0xFFE1E7E4),
    surface = Color(0xFF101614), onSurface = Color(0xFFE1E7E4),
    surfaceVariant = Color(0xFF2A3531), onSurfaceVariant = Color(0xFFA9B7B1),
    surfaceContainerLowest = Color(0xFF0B100E), surfaceContainerLow = Color(0xFF18201D),
    surfaceContainer = Color(0xFF1B2421), surfaceContainerHigh = Color(0xFF232D29), surfaceContainerHighest = Color(0xFF2A3531),
    outline = Color(0xFF7F8E88), outlineVariant = Color(0xFF35423D),
    error = Color(0xFFF2B8B5), onError = Color(0xFF601410), errorContainer = Color(0xFF6B2420), onErrorContainer = Color(0xFFF9DEDC),
)

/** Digits of equal width, so amounts line up in lists. */
const val TABULAR = "tnum"

private val type = Typography().run {
    copy(
        displayMedium = displayMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun LaicaiTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, typography = type, content = content)
