package com.ramesh.ondeviceai.ui.theme

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// ── Palette ────────────────────────────────────────────────────
val Obsidian      = Color(0xFF0A0A0F)
val DeepVoid      = Color(0xFF0F0F18)
val SurfaceDark   = Color(0xFF141420)
val SurfaceCard   = Color(0xFF1A1A28)
val SurfaceRaised = Color(0xFF20203A)
val BorderSubtle  = Color(0xFF2A2A45)
val BorderGlow    = Color(0xFF3D3D6B)

val ArcaneViolet  = Color(0xFF7C6AF7)   // primary accent
val ArcaneLight   = Color(0xFFA99CF9)   // lighter variant
val ArcaneDim     = Color(0xFF4A4080)   // dimmed
val NeonTeal      = Color(0xFF00D4C8)   // secondary accent
val NeonTealDim   = Color(0xFF00897B)
val WarmAmber     = Color(0xFFFFB74D)   // user bubble accent
val DangerRose    = Color(0xFFFF6B8A)

val TextPrimary   = Color(0xFFF0EFFF)
val TextSecondary = Color(0xFF9B99CC)
val TextMuted     = Color(0xFF5C5A8A)

private val DarkColorScheme = darkColorScheme(
    primary           = ArcaneViolet,
    onPrimary         = Color.White,
    secondary         = NeonTeal,
    onSecondary       = Obsidian,
    background        = Obsidian,
    onBackground      = TextPrimary,
    surface           = SurfaceDark,
    onSurface         = TextPrimary,
    surfaceVariant    = SurfaceCard,
    onSurfaceVariant  = TextSecondary,
    outline           = BorderSubtle,
    error             = DangerRose,
)

@Composable
fun GemmaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography  = GemmaTypography,
        content     = content
    )
}
