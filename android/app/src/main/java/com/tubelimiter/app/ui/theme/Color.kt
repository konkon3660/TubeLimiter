package com.tubelimiter.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Same indigo brand as the Chrome extension's `common.css` (`--primary-color` etc.) so the
 * two clients read as one product. Fixed palette on purpose — Material You dynamic color
 * would drift the app's color off the extension's per device.
 *
 * Every role is filled in, not just the handful the screens name directly: a role left out
 * falls back to Material's baseline purple, and chips, the navigation-bar indicator and card
 * containers all read those roles. That mix of slate and stray purple was most of why the old
 * screens looked off-brand.
 *
 * Contrast was checked pair by pair (WCAG AA, 4.5:1 for text, 3:1 for graphics such as the
 * heatmap cells and text-field outlines) against the container each color actually sits on.
 */
val BrandIndigo = Color(0xFF4F46E5)

internal val LightColors = lightColorScheme(
    primary = BrandIndigo,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF312E81),
    inversePrimary = Color(0xFFA5B4FC),
    secondary = Color(0xFF5C5F7E),
    onSecondary = Color(0xFFFFFFFF),
    // Selected FilterChip / SegmentedButton and the navigation-bar pill: brand-tinted rather
    // than baseline lavender.
    secondaryContainer = Color(0xFFE0E7FF),
    onSecondaryContainer = Color(0xFF312E81),
    tertiary = Color(0xFF0F766E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCCFBF1),
    onTertiaryContainer = Color(0xFF134E4A),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    // One UI layering: a cool-grey page with white cards on it.
    background = Color(0xFFF3F4F8),
    onBackground = Color(0xFF1F2937),
    surface = Color(0xFFF3F4F8),
    onSurface = Color(0xFF1F2937),
    surfaceVariant = Color(0xFFE2E5EC),
    onSurfaceVariant = Color(0xFF4B5563),
    surfaceTint = BrandIndigo,
    inverseSurface = Color(0xFF1F2937),
    inverseOnSurface = Color(0xFFF3F4F8),
    outline = Color(0xFF6B7280),
    outlineVariant = Color(0xFFD1D5DB),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFF3F4F8),
    surfaceDim = Color(0xFFDDE0E7),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEEF0F5),
    surfaceContainerHigh = Color(0xFFE8EAF0),
    surfaceContainerHighest = Color(0xFFE2E5EC),
)

/**
 * Dark scheme tuned for the AMOLED panels this mostly runs on: the page is effectively black
 * (pixels off) and cards sit one step above it. Not #000000 exactly — pure black next to dark
 * grey smears visibly while scrolling on OLED.
 *
 * Primary flips to a light indigo here. The brand #4F46E5 is only ~2.7:1 on near-black, too
 * low for the countdown and other primary-colored text.
 */
internal val DarkColors = darkColorScheme(
    primary = Color(0xFFA5B4FC),
    onPrimary = Color(0xFF1E1B4B),
    primaryContainer = Color(0xFF3730A3),
    onPrimaryContainer = Color(0xFFE0E7FF),
    inversePrimary = BrandIndigo,
    secondary = Color(0xFFC3C5E0),
    onSecondary = Color(0xFF2D3048),
    secondaryContainer = Color(0xFF2E3160),
    onSecondaryContainer = Color(0xFFE0E7FF),
    tertiary = Color(0xFF5EEAD4),
    onTertiary = Color(0xFF042F2E),
    tertiaryContainer = Color(0xFF134E4A),
    onTertiaryContainer = Color(0xFFCCFBF1),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF5C1A1A),
    onErrorContainer = Color(0xFFFECACA),
    background = Color(0xFF050608),
    onBackground = Color(0xFFECEEF3),
    surface = Color(0xFF050608),
    onSurface = Color(0xFFECEEF3),
    surfaceVariant = Color(0xFF2C2F38),
    onSurfaceVariant = Color(0xFFAEB4C2),
    surfaceTint = Color(0xFFA5B4FC),
    inverseSurface = Color(0xFFECEEF3),
    inverseOnSurface = Color(0xFF1A1C22),
    outline = Color(0xFF8A90A0),
    outlineVariant = Color(0xFF3A3D47),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2C2F38),
    surfaceDim = Color(0xFF050608),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF15171C),
    surfaceContainer = Color(0xFF1A1C22),
    surfaceContainerHigh = Color(0xFF23262E),
    surfaceContainerHighest = Color(0xFF2C2F38),
)

/**
 * Meanings Material's [androidx.compose.material3.ColorScheme] has no role for: the
 * success/warning tones of status pills and banners, and the three heatmap grades the extension
 * dashboard also uses (perfect / success / over).
 *
 * The heatmap grades are inverted in dark: the deep green that reads as "strongest" on white
 * would be the dimmest cell on black, so perfect gets the bright green there instead.
 */
@Immutable
data class StatusColors(
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val heatmapPerfect: Color,
    val heatmapSuccess: Color,
    val heatmapOver: Color,
)

internal val LightStatusColors = StatusColors(
    success = Color(0xFF047857),
    successContainer = Color(0xFFD1FAE5),
    onSuccessContainer = Color(0xFF065F46),
    warning = Color(0xFFD97706),
    warningContainer = Color(0xFFFEF3C7),
    onWarningContainer = Color(0xFF92400E),
    heatmapPerfect = Color(0xFF14532D),
    heatmapSuccess = Color(0xFF16A34A),
    heatmapOver = Color(0xFFDC2626),
)

internal val DarkStatusColors = StatusColors(
    success = Color(0xFF34D399),
    successContainer = Color(0xFF0B3B2E),
    onSuccessContainer = Color(0xFF6EE7B7),
    warning = Color(0xFFFBBF24),
    warningContainer = Color(0xFF3A2A05),
    onWarningContainer = Color(0xFFFCD34D),
    heatmapPerfect = Color(0xFF4ADE80),
    heatmapSuccess = Color(0xFF15803D),
    heatmapOver = Color(0xFFF87171),
)

val LocalStatusColors = staticCompositionLocalOf { LightStatusColors }
