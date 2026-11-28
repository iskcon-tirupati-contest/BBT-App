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

val NavyDeep = Color(0xFF0B1B3A)
val NavyMid = Color(0xFF16325C)
val NavySoft = Color(0xFF1E3F6F)
val Gold = Color(0xFFD4A017)
val GoldSoft = Color(0xFFF2D27A)
val Saffron = Color(0xFFE07A2F)
val Mist = Color(0xFFF4F7FB)
val Ink = Color(0xFF101828)
val Success = Color(0xFF1F8A5B)
val Danger = Color(0xFFC0392B)

private val DarkColors = darkColorScheme(
    primary = Gold,
    onPrimary = NavyDeep,
    secondary = Saffron,
    onSecondary = Color.White,
    tertiary = GoldSoft,
    background = NavyDeep,
    onBackground = Color.White,
    surface = NavyMid,
    onSurface = Color.White,
    surfaceVariant = NavySoft,
    onSurfaceVariant = GoldSoft,
    outline = Color(0xFF3C567F)
)

private val LightColors = lightColorScheme(
    primary = NavyDeep,
    onPrimary = Color.White,
    secondary = Saffron,
    onSecondary = Color.White,
    tertiary = Gold,
    background = Mist,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFE8EEF8),
    onSurfaceVariant = NavyMid,
    outline = Color(0xFFC9D4E8)
)

private val BbtTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 44.sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp
    ),
    titleLarge = TextStyle(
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
