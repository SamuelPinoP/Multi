package com.example.multi.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * Material 3's color roles, set from Multi's named colors as DESIGN.md maps
 * them: `primary` is `accent`, `background` is `canvas`, `surface` and
 * `surfaceContainer` are `surface`, and so on.
 *
 * The roles DESIGN.md doesn't name follow the same idea:
 *  - Multi has one accent, so `secondary` and `tertiary` repeat `primary`.
 *  - `surfaceVariant` is `sunken`, the fill of tracks and empty day chips.
 *  - `surfaceContainerLow` is `raised`, because Material's sheets and menu
 *    drawer use it, and `surfaceContainerHighest` is `hover`.
 *  - `surfaceTint` is `surface`, so tonal elevation adds no tint: borders set
 *    cards apart, and things that float are `raised`.
 *  - `scrim` is the scrim's color without its opacity, because Material adds
 *    its own. What is behind a sheet, a dialog or the menu has
 *    `MultiTheme.colors.scrim` as it is (`PageBehind.kt`).
 */
internal fun MultiColors.toColorScheme(dark: Boolean): ColorScheme {
    val otherTheme = if (dark) LightMultiColors else DarkMultiColors
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent,
        onPrimary = accentInk,
        primaryContainer = accentSoft,
        onPrimaryContainer = accent,
        inversePrimary = otherTheme.accent,
        secondary = accent,
        onSecondary = accentInk,
        secondaryContainer = accentSoft,
        onSecondaryContainer = accent,
        tertiary = accent,
        onTertiary = accentInk,
        tertiaryContainer = accentSoft,
        onTertiaryContainer = accent,
        background = canvas,
        onBackground = ink,
        surface = surface,
        onSurface = ink,
        surfaceVariant = sunken,
        onSurfaceVariant = muted,
        surfaceTint = surface,
        inverseSurface = ink,
        inverseOnSurface = canvas,
        error = danger,
        onError = accentInk,
        errorContainer = dangerSoft,
        onErrorContainer = danger,
        outline = muted,
        outlineVariant = line,
        scrim = scrim.copy(alpha = 1f),
        surfaceBright = raised,
        surfaceDim = canvas,
        surfaceContainerLowest = surface,
        surfaceContainerLow = raised,
        surfaceContainer = surface,
        surfaceContainerHigh = raised,
        surfaceContainerHighest = hover,
    )
}

private val LightColorScheme = LightMultiColors.toColorScheme(dark = false)
private val DarkColorScheme = DarkMultiColors.toColorScheme(dark = true)

val LocalMultiColors = staticCompositionLocalOf { LightMultiColors }

/**
 * Applies Multi's look, AI Multi's teal colors and Geist type as DESIGN.md
 * describes them, to [content]: Material 3's colors, type and shapes, and
 * Multi's own named colors, type styles and spacing. What [content] opens
 * over itself, a sheet or a dialog, blurs and shades it ([PageWindow]).
 *
 * The colors never come from the wallpaper (Android's dynamic color), so Multi
 * looks the same on every phone.
 */
@Composable
fun MultiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.Transparent.toArgb()
            // Behind its three buttons, Android would add a strip of its own, which
            // stays as it is while the menu blurs and shades the page (#972).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        }
    }

    CompositionLocalProvider(
        LocalMultiColors provides if (darkTheme) DarkMultiColors else LightMultiColors,
        LocalMultiTypography provides DefaultMultiTypography,
        LocalSpacing provides Spacing(),
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            typography = Typography,
            shapes = Shapes,
        ) { PageWindow(content) }
    }
}

/** Multi's named colors, type styles and spacing: `MultiTheme.colors.accent`, `MultiTheme.spacing.lg`. */
object MultiTheme {
    val colors: MultiColors
        @Composable get() = LocalMultiColors.current

    val typography: MultiTypography
        @Composable get() = LocalMultiTypography.current

    val spacing: Spacing
        @Composable get() = LocalSpacing.current
}
