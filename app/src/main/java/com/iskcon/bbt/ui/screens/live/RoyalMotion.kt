package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.cos
import kotlin.math.sin

/*
 * Motion kit for the premium UI: springy press, staggered entrance, count-up figures, live pulse,
 * shimmer and shine, slow mandala, and the animated "payment successful" burst.
 */

/** Click that shrinks a little under the finger and springs back (with a light haptic tick). */
fun Modifier.bouncyClick(enabled: Boolean = true, haptic: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && enabled) 0.94f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press"
    )
    val feedback = LocalHapticFeedback.current
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, enabled = enabled) {
            if (haptic) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
}

/** Fades and lifts content in the first time it appears; [index] staggers a list of blocks. */
fun Modifier.staggerIn(index: Int = 0, stepMs: Int = 60): Modifier = composed {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay((index * stepMs).toLong())
        progress.animateTo(1f, tween(480, easing = FastOutSlowInEasing))
    }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 36.dp.toPx()
    }
}

/** Rupee figure that counts up to its value (and re-counts when the value changes). */
@Composable
fun AnimatedRupees(paise: Long, style: TextStyle, color: Color, modifier: Modifier = Modifier, fontWeight: FontWeight? = null) {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(paise) { anim.animateTo(paise.toFloat(), tween(900, easing = FastOutSlowInEasing)) }
    // At the end the exact figure: the moving number is rounded for large sums.
    Text(formatRupees(if (anim.value == paise.toFloat()) paise else anim.value.toLong()), style = style, color = color, modifier = modifier, fontWeight = fontWeight, maxLines = 1)
}

/** Whole number that counts up to its value. */
@Composable
fun AnimatedCount(value: Long, style: TextStyle, color: Color, modifier: Modifier = Modifier, suffix: String = "") {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(value) { anim.animateTo(value.toFloat(), tween(800, easing = FastOutSlowInEasing)) }
    Text("%,d".format(anim.value.toLong()) + suffix, style = style, color = color, modifier = modifier, maxLines = 1)
}

/** "Live" dot with a ring that keeps breathing outwards. */
@Composable
fun PulseDot(color: Color = Success, size: Dp = 10.dp) {
    val t = rememberInfiniteTransition(label = "pulse")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "p")
    Box(Modifier.size(size * 2.2f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(color.copy(alpha = (1f - p) * 0.45f), radius = this.size.minDimension / 2 * (0.45f + 0.55f * p))
        }
        Box(Modifier.size(size).clip(CircleShape).background(color))
    }
}

/** Grey sweep for placeholders while data loads. */
fun Modifier.shimmer(): Modifier = composed {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(-1f, 2f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "x")
    background(Color(0xFFEDE3D2)).drawWithContent {
        drawContent()
        val w = size.width
        drawRect(
            Brush.linearGradient(
                listOf(Color.Transparent, Color.White.copy(alpha = 0.6f), Color.Transparent),
                start = Offset(w * x - w * 0.4f, 0f), end = Offset(w * x, size.height)
            )
        )
    }
}

/** A soft diagonal highlight that glides across a card every few seconds (wallet-card shine). */
fun Modifier.shine(periodMs: Int = 3800, alpha: Float = 0.22f): Modifier = composed {
    val t = rememberInfiniteTransition(label = "shine")
    val x by t.animateFloat(
        -0.6f, 1.6f,
        infiniteRepeatable(tween(periodMs, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "x"
    )
    drawWithContent {
        drawContent()
        val w = size.width
        drawRect(
            Brush.linearGradient(
                listOf(Color.Transparent, Color.White.copy(alpha = alpha), Color.Transparent),
                start = Offset(w * x - w * 0.25f, 0f), end = Offset(w * x + w * 0.05f, size.height)
            )
        )
    }
}

/** Concentric petals that turn very slowly: temple mandala behind heroes and the login logo. */
@Composable
fun RotatingMandala(modifier: Modifier, color: Color = Gold, periodMs: Int = 60000, alpha: Float = 0.14f) {
    val t = rememberInfiniteTransition(label = "mandala")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(periodMs, easing = LinearEasing)), label = "a")
    Canvas(modifier.rotate(angle)) {
        val c = center
        val r = size.minDimension / 2
        val stroke = Stroke(1.4f)
        for (ring in 1..4) drawCircle(color.copy(alpha = alpha), radius = r * ring / 4.2f, center = c, style = stroke)
        val petals = 16
        for (i in 0 until petals) {
            val a = Math.toRadians((360.0 / petals) * i)
            val tip = Offset(c.x + (r * 0.98f * cos(a)).toFloat(), c.y + (r * 0.98f * sin(a)).toFloat())
            val l = Math.toRadians((360.0 / petals) * i - 9)
            val rr = Math.toRadians((360.0 / petals) * i + 9)
            val p = Path().apply {
                moveTo(c.x + (r * 0.55f * cos(l)).toFloat(), c.y + (r * 0.55f * sin(l)).toFloat())
                quadraticTo(tip.x, tip.y, c.x + (r * 0.55f * cos(rr)).toFloat(), c.y + (r * 0.55f * sin(rr)).toFloat())
            }
            drawPath(p, color.copy(alpha = alpha * 1.3f), style = stroke)
        }
    }
}

/**
 * Payment-successful burst: a ring ripples out, the disc pops in, the tick draws itself and
 * saffron/gold confetti flies outward. [offline] uses gold instead of green.
 */
@Composable
fun SuccessBurst(offline: Boolean = false, size: Dp = 110.dp) {
    val disc = remember { Animatable(0f) }
    val tick = remember { Animatable(0f) }
    val burst = remember { Animatable(0f) }
    val feedback = LocalHapticFeedback.current
    LaunchedEffect(Unit) {
        launch { burst.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
        disc.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow))
        feedback.performHapticFeedback(HapticFeedbackType.LongPress)
        tick.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
    }
    val main = if (offline) Gold else Success
    val confetti = listOf(Saffron, Gold, SaffronDeep, GoldSoft, main)
    Canvas(Modifier.size(size)) {
        val c = center
        val r = this.size.minDimension / 2
        val b = burst.value
        // Ripple ring
        drawCircle(main.copy(alpha = (1f - b) * 0.35f), radius = r * (0.5f + 0.5f * b), center = c, style = Stroke(r * 0.08f))
        // Confetti
        for (i in 0 until 14) {
            val a = Math.toRadians(i * (360.0 / 14) + 8)
            val dist = r * (0.45f + 0.55f * b)
            val pos = Offset(c.x + (dist * cos(a)).toFloat(), c.y + (dist * sin(a)).toFloat())
            val col = confetti[i % confetti.size].copy(alpha = (1f - b * b).coerceIn(0f, 1f))
            if (i % 2 == 0) drawCircle(col, radius = r * 0.055f, center = pos)
            else drawRect(col, topLeft = Offset(pos.x - r * 0.04f, pos.y - r * 0.04f), size = androidx.compose.ui.geometry.Size(r * 0.08f, r * 0.08f))
        }
        // Disc
        drawCircle(main, radius = r * 0.56f * disc.value, center = c)
        // Tick, drawn progressively
        if (tick.value > 0f) {
            val path = Path().apply {
                moveTo(c.x - r * 0.24f, c.y + r * 0.01f)
                lineTo(c.x - r * 0.06f, c.y + r * 0.19f)
                lineTo(c.x + r * 0.27f, c.y - r * 0.17f)
            }
            val measure = PathMeasure()
            measure.setPath(path, false)
            val seg = Path()
            measure.getSegment(0f, measure.length * tick.value, seg, true)
            drawPath(seg, Color.White, style = Stroke(width = r * 0.11f, cap = StrokeCap.Round))
        }
    }
}

/** Tabs slide left/right by their order, Swiggy-style, instead of a flat crossfade. */
fun <T : Enum<T>> AnimatedContentTransitionScope<T>.slideByOrder(): ContentTransform {
    val forward = targetState.ordinal >= initialState.ordinal
    val dir = if (forward) 1 else -1
    return (slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { w -> dir * w / 5 } + fadeIn(tween(260))) togetherWith
        (slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { w -> -dir * w / 5 } + fadeOut(tween(180)))
}

/** Good morning / afternoon / evening in IST. */
fun istGreeting(): String {
    val h = LocalTime.now(ZoneId.of("Asia/Kolkata")).hour
    return when {
        h < 12 -> "Good morning"
        h < 17 -> "Good afternoon"
        else -> "Good evening"
    }
}

/** Hare Krishna salutation used on heroes (fits a temple book stall better than "Hi"). */
fun salutation(name: String): String = "Hare Krishna, " + name.trim().split(" ").firstOrNull().orEmpty().ifBlank { "devotee" }
