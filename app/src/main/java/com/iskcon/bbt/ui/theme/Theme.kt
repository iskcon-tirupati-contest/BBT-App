package com.iskcon.bbt.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Maroon = Color(0xFF6B1E2A)
val MaroonDeep = Color(0xFF7A1F2B)
val MaroonSoft = Color(0xFF8E3A45)
val Gold = Color(0xFFD4A017)
val GoldSoft = Color(0xFFF2D27A)
val Saffron = Color(0xFFE07A2F)
val Cream = Color(0xFFFBF6EE)
val Ink = Color(0xFF101828)
val Success = Color(0xFF1F8A5B)
/** Deep orange: deliberately unlike the maroon brand so problems never look like decoration. */
val Danger = Color(0xFFD84315)

/** Kept for legacy screens; maps to maroon brand. */
val NavyDeep = Maroon
val NavyMid = MaroonDeep
val Mist = Cream

private val DarkColors = darkColorScheme(
    primary = Gold,
    onPrimary = Maroon,
    secondary = Saffron,
    onSecondary = Color.White,
    tertiary = GoldSoft,
    background = Maroon,
    onBackground = Color.White,
    surface = MaroonDeep,
    onSurface = Color.White,
    surfaceVariant = MaroonSoft,
    onSurfaceVariant = GoldSoft,
    outline = Color(0xFFA86B74)
)

private val LightColors = lightColorScheme(
    primary = Maroon,
    onPrimary = Color.White,
    secondary = Saffron,
    onSecondary = Color.White,
    tertiary = Gold,
    background = Cream,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFF3E8DC),
    onSurfaceVariant = MaroonDeep,
    outline = Color(0xFFD9C7B2),
    error = Danger,
    onError = Color.White
)

private val BbtTypography = Typography(
    displayLarge = TextStyle(
        fontFeatureSettings = "tnum",
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 44.sp
    ),
    headlineLarge = TextStyle(
        fontFeatureSettings = "tnum",
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp
    ),
    headlineMedium = TextStyle(
        fontFeatureSettings = "tnum",
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp
    ),
    titleLarge = TextStyle(
        fontFeatureSettings = "tnum",
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp
    ),
    headlineSmall = TextStyle(
        fontFeatureSettings = "tnum",
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp
    ),
    displaySmall = TextStyle(
        fontFeatureSettings = "tnum",
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp
    )
)

fun rupees(paise: Int): String = "₹%,d".format(paise / 100)

val MotionFast = tween<Float>(420, easing = FastOutSlowInEasing)
val MotionMedium = tween<Float>(650, easing = FastOutSlowInEasing)

@Composable
fun BbtTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = BbtTypography,
        content = content
    )
}
