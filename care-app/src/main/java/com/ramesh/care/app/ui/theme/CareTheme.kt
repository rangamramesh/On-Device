package com.ramesh.care.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Colours from the "Care app screens" design (tokens note on the canvas): a calm teal primary,
 * blue secondary for device values and patient statements, amber for "please check", red for
 * errors and recording, green for privacy. Roboto via the Material 3 type scale.
 */
private val LightColors = lightColorScheme(
    primary = Color(0xFF006A64), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF9DF2E9), onPrimaryContainer = Color(0xFF00201E),
    secondary = Color(0xFF3F5F90), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD6E3FF), onSecondaryContainer = Color(0xFF001B3E),
    tertiary = Color(0xFF835500), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDDB4), onTertiaryContainer = Color(0xFF291800),
    error = Color(0xFFBA1B1A), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD5), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF5FBF9), onBackground = Color(0xFF171D1C),
    surface = Color(0xFFF5FBF9), onSurface = Color(0xFF171D1C),
    surfaceVariant = Color(0xFFE3EAE8), onSurfaceVariant = Color(0xFF3F4947),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFEFF5F3),
    surfaceContainer = Color(0xFFE9EFED), surfaceContainerHigh = Color(0xFFE3EAE8),
    surfaceContainerHighest = Color(0xFFDDE4E2),
    outline = Color(0xFF6F7977), outlineVariant = Color(0xFFBEC9C6),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF74D7CE), onPrimary = Color(0xFF003733),
    primaryContainer = Color(0xFF00504B), onPrimaryContainer = Color(0xFF90F4EA),
    secondary = Color(0xFFA9C7FF), onSecondary = Color(0xFF0B305F),
    secondaryContainer = Color(0xFF264777), onSecondaryContainer = Color(0xFFD6E3FF),
    tertiary = Color(0xFFFFB954), onTertiary = Color(0xFF452B00),
    tertiaryContainer = Color(0xFF633F00), onTertiaryContainer = Color(0xFFFFDDB4),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690004),
    errorContainer = Color(0xFF930009), onErrorContainer = Color(0xFFFFDAD5),
    background = Color(0xFF0E1514), onBackground = Color(0xFFDDE4E2),
    surface = Color(0xFF0E1514), onSurface = Color(0xFFDDE4E2),
    surfaceVariant = Color(0xFF3F4947), onSurfaceVariant = Color(0xFFBEC9C6),
    surfaceContainerLowest = Color(0xFF090F0E), surfaceContainerLow = Color(0xFF171D1C),
    surfaceContainer = Color(0xFF1B2120), surfaceContainerHigh = Color(0xFF252B2A),
    surfaceContainerHighest = Color(0xFF303635),
    outline = Color(0xFF889391), outlineVariant = Color(0xFF3F4947),
)

/** Colours Material 3 has no slot for: "saved / private" green. */
@Immutable
data class CareExtraColors(val success: Color, val successContainer: Color, val onSuccessContainer: Color)

private val LightExtra = CareExtraColors(Color(0xFF1B6E3A), Color(0xFFA6F4B5), Color(0xFF00210B))
private val DarkExtra = CareExtraColors(Color(0xFF8BD79B), Color(0xFF005227), Color(0xFFA6F4B5))

private val LocalExtra = staticCompositionLocalOf { LightExtra }

object CareTheme {
    val extra: CareExtraColors
        @Composable @ReadOnlyComposable get() = LocalExtra.current
}

@Composable
fun CareTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalExtra provides if (darkTheme) DarkExtra else LightExtra) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = Typography(),
            content = content,
        )
    }
}
