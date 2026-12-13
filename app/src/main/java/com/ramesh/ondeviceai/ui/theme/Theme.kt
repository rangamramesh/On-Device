package com.ramesh.ondeviceai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.ramesh.ondeviceai.ui.theme.Palette as P

/** Light scheme: matches the "Color · Light" variables in Figma. */
internal val LightColors = lightColorScheme(
    primary = P.Violet40, onPrimary = P.N100, primaryContainer = P.Violet90, onPrimaryContainer = P.Violet10,
    secondary = P.Teal40, onSecondary = P.N100, secondaryContainer = P.Teal90, onSecondaryContainer = P.Teal10,
    tertiary = P.Amber40, onTertiary = P.N100, tertiaryContainer = P.Amber90, onTertiaryContainer = P.Amber10,
    error = P.Error40, onError = P.N100, errorContainer = P.Error90, onErrorContainer = P.Error10,
    background = P.N98, onBackground = P.N10, surface = P.N98, onSurface = P.N10,
    surfaceVariant = P.N90, onSurfaceVariant = P.NV30,
    surfaceContainerLowest = P.N100, surfaceContainerLow = P.N96, surfaceContainer = P.N94,
    surfaceContainerHigh = P.N92, surfaceContainerHighest = P.N90,
    inverseSurface = P.N20, inverseOnSurface = P.N95, inversePrimary = P.Violet80,
    outline = P.NV50, outlineVariant = P.NV80, scrim = P.N0,
)

/** Dark scheme: matches the "Color · Dark" variables in Figma. */
internal val DarkColors = darkColorScheme(
    primary = P.Violet80, onPrimary = P.Violet20, primaryContainer = P.Violet30, onPrimaryContainer = P.Violet90,
    secondary = P.Teal80, onSecondary = P.Teal20, secondaryContainer = P.Teal30, onSecondaryContainer = P.Teal90,
    tertiary = P.Amber80, onTertiary = P.Amber20, tertiaryContainer = P.Amber30, onTertiaryContainer = P.Amber90,
    error = P.Error80, onError = P.Error20, errorContainer = P.Error30, onErrorContainer = P.Error90,
    background = P.N6, onBackground = P.N90, surface = P.N6, onSurface = P.N90,
    surfaceVariant = P.N22, onSurfaceVariant = P.NV80,
    surfaceContainerLowest = P.N4, surfaceContainerLow = P.N10, surfaceContainer = P.N12,
    surfaceContainerHigh = P.N17, surfaceContainerHighest = P.N22,
    inverseSurface = P.N90, inverseOnSurface = P.N20, inversePrimary = P.Violet40,
    outline = P.NV60, outlineVariant = P.NV30, scrim = P.N0,
)

/** M3 shape scale (Figma "shape/*" variables). */
internal val GemmaShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** App theme: follows the system light/dark setting. */
@Composable
fun GemmaTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = GemmaTypography,
        shapes = GemmaShapes,
        content = content,
    )
}
