package com.example.eplmatchcenter.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * Design system — NextLaga brand on OLED dark:
 *  - Palette taken from the NextLaga monogram: vivid green #00CD5F accent on
 *    near-black neutral surfaces (no navy tint). Tonal hierarchy only:
 *    background → surface → surfaceVariant → surfaceHigh. No gradients,
 *    no card borders.
 *  - One brand accent plus restrained status colors (live red, warning
 *    amber). Everything else stays neutral.
 *  - Consistent corner radii (8 / 10 / 14 / 16 / 24 dp) and a 4dp spacing
 *    rhythm. Titles are SemiBold via the theme, so screens stay lean.
 */
val AppBackground = Color(0xFF070809)
val AppSurface = Color(0xFF0E1013)
val AppSurfaceVariant = Color(0xFF161A1F)
val AppSurfaceHigh = Color(0xFF1B2127)
val BrandDeep = Color(0xFF0A3D26)
val BrandAccent = Color(0xFF00CD5F)
val ChalkWhite = Color(0xFFF5F8FD)
val MutedText = Color(0xFF98A2A6)
val LiveRed = Color(0xFFFF5C6E)
val LiveRedContainer = Color(0xFF331622)
val WarningAmber = Color(0xFFFFC65C)
val WinGreen = Color(0xFF4ADE9C)
val Outline = Color(0xFF23282E)

private val ColorScheme = darkColorScheme(
    primary = BrandAccent,
    onPrimary = Color(0xFF04130A),
    primaryContainer = BrandDeep,
    onPrimaryContainer = Color(0xFFB8F5D4),
    secondary = Color(0xFF9FB0B8),
    onSecondary = AppBackground,
    secondaryContainer = AppSurfaceVariant,
    onSecondaryContainer = ChalkWhite,
    tertiary = LiveRed,
    onTertiary = Color.White,
    tertiaryContainer = LiveRedContainer,
    background = AppBackground,
    onBackground = ChalkWhite,
    surface = AppSurface,
    onSurface = ChalkWhite,
    surfaceVariant = AppSurfaceVariant,
    onSurfaceVariant = MutedText,
    outline = Outline,
    error = LiveRed,
    onError = Color.White,
)

/** Shared corner-radius vocabulary: small chips → hero cards. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

/** Titles are SemiBold once, here — screens never repeat font weights. */
private val AppTypography = Typography().let { base ->
    base.copy(
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun EplMatchCenterTheme(content: @Composable () -> Unit) {
    // Always-dark OLED-optimized theme (isSystemInDarkTheme() kept for future
    // light variant work; unused for now by design).
    @Suppress("UNUSED_EXPRESSION")
    isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = ColorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
