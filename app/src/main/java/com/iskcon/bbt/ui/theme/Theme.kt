package com.iskcon.bbt.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Royal palette: temple-night navy, saffron, antique gold on parchment cream.
val Navy = Color(0xFF13294B)
val NavyDeep = Color(0xFF0A1A33)
val NavyMid = Color(0xFF1F3B68)
val Saffron = Color(0xFFF08A24)
val SaffronDeep = Color(0xFFE0661A)
val SaffronSoft = Color(0xFFFFE6C7)
val Gold = Color(0xFFD9A441)
val GoldSoft = Color(0xFFF3DDA8)
val Cream = Color(0xFFFBF4E8)
val Parchment = Color(0xFFF4E7D1)
val Ink = Color(0xFF1A2238)
val Success = Color(0xFF1E8E4E)
/** Crimson: deliberately unlike saffron so problems never look like a button. */
val Danger = Color(0xFFC62828)
val Mist = Cream

private val LightColors = lightColorScheme(
    primary = SaffronDeep,
    onPrimary = Color.White,
    primaryContainer = SaffronSoft,
    onPrimaryContainer = Color(0xFF6A3200),
    secondary = Navy,
    onSecondary = Color.White,
    secondaryContainer = SaffronSoft,
    onSecondaryContainer = Color(0xFF6A3200),
    tertiary = Gold,
    background = Cream,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Parchment,
    onSurfaceVariant = Color(0xFF5B4A35),
    outline = Color(0xFFD9C3A0),
    outlineVariant = Color(0xFFEADBC0),
    error = Danger,
    onError = Color.White,
    onTertiary = Navy,
    tertiaryContainer = GoldSoft,
    onTertiaryContainer = Color(0xFF5A4300),
    // Material's default container tones are lavender; replace them with warm parchment so cards, bars and dialogs match.
    surfaceTint = Gold,
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFEFE3CF),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFAF2),
    surfaceContainer = Color(0xFFFBF2E3),
    surfaceContainerHigh = Color(0xFFF8EDDB),
    surfaceContainerHighest = Color(0xFFF4E7D1),
    inverseSurface = Navy,
    inverseOnSurface = Cream,
    inversePrimary = GoldSoft
)

/** Admin identity: royal navy and antique gold on cool ivory, so the admin app never looks like a seller phone. */
val Ivory = Color(0xFFF7F5EF)
val AdminLine = Color(0xFFD9DEE8)
private val AdminColors = LightColors.copy(
    primary = Navy,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE5F3),
    onPrimaryContainer = NavyDeep,
    secondary = Gold,
    onSecondary = NavyDeep,
    // Selected filter chips and tonal buttons: navy with gold text.
    secondaryContainer = Navy,
    onSecondaryContainer = GoldSoft,
    background = Ivory,
    // Cards: warm white with gold outlines instead of grey.
    surfaceVariant = Color(0xFFFFFBF2),
    onSurfaceVariant = Color(0xFF5B6478),
    outline = Color(0xFFE0C47A),
    outlineVariant = Color(0xFFF0E2BD),
    surfaceTint = Color.Transparent,
    surfaceContainerLow = Color(0xFFFFFDF8),
    surfaceContainer = Color(0xFFFFFBF2),
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFFFFCF5)
)

private val AdminShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/** Wraps admin screens: same typography, navy/gold colours. */
@Composable
fun BbtAdminTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AdminColors, typography = BbtTypography, shapes = AdminShapes, content = content)
}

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
        // The royal theme is designed for light (bright stalls, sunlight); dark mode keeps the same palette.
        colorScheme = LightColors,
        typography = BbtTypography,
        content = content
    )
}
