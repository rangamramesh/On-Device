package com.ramesh.ondeviceai.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.unit.sp
import com.ramesh.ondeviceai.R

val provider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs
)

val DmSansName = GoogleFont("DM Sans")
val DmSans = FontFamily(
    Font(googleFont = DmSansName, fontProvider = provider, weight = FontWeight.Normal),
    Font(googleFont = DmSansName, fontProvider = provider, weight = FontWeight.Medium),
    Font(googleFont = DmSansName, fontProvider = provider, weight = FontWeight.Bold),
)

val DmMonoName = GoogleFont("DM Mono")
val DmMono = FontFamily(
    Font(googleFont = DmMonoName, fontProvider = provider, weight = FontWeight.Normal)
)

val GemmaTypography = Typography(
    displayLarge  = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Bold,   fontSize = 32.sp, letterSpacing = (-1).sp),
    displayMedium = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Bold,   fontSize = 26.sp, letterSpacing = (-0.5).sp),
    headlineMedium= TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Medium, fontSize = 20.sp),
    titleLarge    = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Medium, fontSize = 17.sp),
    titleMedium   = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Medium, fontSize = 14.sp, letterSpacing = 0.1.sp),
    bodyLarge     = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 24.sp),
    bodyMedium    = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall     = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp),
    labelSmall    = TextStyle(fontFamily = DmMono, fontWeight = FontWeight.Normal, fontSize = 11.sp, letterSpacing = 0.5.sp),
)
