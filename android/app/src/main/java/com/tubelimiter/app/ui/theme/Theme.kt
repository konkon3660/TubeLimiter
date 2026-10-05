package com.tubelimiter.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable

/**
 * Text uses Material 3's own type scale untouched (Display/Headline/Title/Body/Label), so
 * screens pick a role rather than a size and every role grows with the system font scale.
 */
@Composable
fun TubeLimiterTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalStatusColors provides if (darkTheme) DarkStatusColors else LightStatusColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = Typography(),
            shapes = AppShapes,
            content = content,
        )
    }
}

/** `MaterialTheme.colorScheme`'s sibling for the colors Material has no role for. */
object AppTheme {
    val statusColors: StatusColors
        @Composable
        @ReadOnlyComposable
        get() = LocalStatusColors.current
}
