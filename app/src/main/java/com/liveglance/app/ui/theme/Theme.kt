package com.liveglance.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// Fallback palettes used only in non-dynamic Robolectric unit tests
private val FallbackLightColors = expressiveLightColorScheme().copy(
    primary = Color(0xFF424E9E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB3BDFC),
    onPrimaryContainer = Color(0xFF141D5C),
    secondary = Color(0xFF5A5D72),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDFE1F9),
    onSecondaryContainer = Color(0xFF171B2C),
    tertiary = Color(0xFF566500),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE7F596),
    onTertiaryContainer = Color(0xFF191E00),
    background = Color(0xFFECEBF8),
    onBackground = Color(0xFF1A1B23),
    surface = Color(0xFFECEBF8),
    onSurface = Color(0xFF1A1B23),
    surfaceVariant = Color(0xFFE3E2F1),
    onSurfaceVariant = Color(0xFF464655),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F1FC),
    surfaceContainer = Color(0xFFECEBF8),
    surfaceContainerHigh = Color(0xFFE4E3F4)
)

private val FallbackDarkColors = darkColorScheme(
    primary = Color(0xFFB8C3FF),
    onPrimary = Color(0xFF18246D),
    primaryContainer = Color(0xFF2F3B84),
    onPrimaryContainer = Color(0xFFDFE2FF),
    secondary = Color(0xFFC3C5DD),
    onSecondary = Color(0xFF2C2F42),
    secondaryContainer = Color(0xFF424659),
    onSecondaryContainer = Color(0xFFDFE1F9),
    tertiary = Color(0xFFCCE065),
    onTertiary = Color(0xFF2B3400),
    tertiaryContainer = Color(0xFF3F4C00),
    onTertiaryContainer = Color(0xFFE7F596),
    background = Color(0xFF1E202C),
    onBackground = Color(0xFFE4E3EE),
    surface = Color(0xFF1E202C),
    onSurface = Color(0xFFE4E3EE),
    surfaceContainerLowest = Color(0xFF12131A),
    surfaceContainerLow = Color(0xFF1A1C26),
    surfaceContainer = Color(0xFF1E202C),
    surfaceContainerHigh = Color(0xFF282B3A)
)

private val LocalIsDarkTheme = staticCompositionLocalOf { false }

/**
 * System wallpaper-tinted canvas matching Pixel Settings / Material 3 Expressive surfaces.
 */
@Composable
fun glancePageBackground(): Color = MaterialTheme.colorScheme.surfaceContainer

/**
 * Adaptive card elevation surface:
 * surfaceContainerHigh in dark mode, surfaceContainerLowest in light mode.
 */
@Composable
fun glanceCardBackground(): Color = if (LocalIsDarkTheme.current) {
    MaterialTheme.colorScheme.surfaceContainerHigh
} else {
    MaterialTheme.colorScheme.surfaceContainerLowest
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LiveGlanceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = remember(context, darkTheme, dynamicColor) {
        when {
            dynamicColor -> {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            darkTheme -> FallbackDarkColors
            else -> FallbackLightColors
        }
    }

    CompositionLocalProvider(LocalIsDarkTheme provides darkTheme) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            content = content
        )
    }
}
