package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Brush
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.NavyMid
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.SaffronDeep

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.BorderStroke
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONObject

enum class Tone { Good, Bad, Warn, Neutral }

/** Small rounded status label: "Shift open", "Short", "Paid". */
@Composable
fun StatusChip(text: String, tone: Tone) {
    val (bg, fg) = when (tone) {
        Tone.Good -> Success.copy(alpha = 0.14f) to Success
        Tone.Bad -> Danger.copy(alpha = 0.12f) to Danger
        Tone.Warn -> Gold.copy(alpha = 0.22f) to Color(0xFF7A5300)
        Tone.Neutral -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

/** Navy brand bar with the BBT emblem, used at the top of every shell and inner screen. */
@Composable
fun BrandBar(title: String, subtitle: String?, trailing: @Composable RowScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(NavyDeep, Navy)))) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BbtEmblem(Modifier.size(30.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif)
                if (!subtitle.isNullOrBlank()) Text(subtitle, color = GoldSoft, style = MaterialTheme.typography.bodyMedium)
            }
            trailing()
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Gold, Color.Transparent))))
    }
}

/** Label-over-number tile for dashboards. */
@Composable
fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** Retry / discard for the one request that may not have reached the server (see LiveScreen.submit). */
class PendingActions(val retry: () -> Unit, val discard: () -> Unit)

private fun pendingLabel(pending: String): String = runCatching {
    when (JSONObject(pending).optString("path")) {
        "/sales" -> "A sale"
        "/payments/razorpay/start" -> "A UPI payment request"
        "/payments/razorpay/emi/start" -> "An EMI payment link"
        "/staff/update" -> "A staff profile update"
        "/sales/void" -> "A sale void"
        else -> "A request"
    }
}.getOrDefault("A request")

@Composable
fun PendingBanner(session: LiveSession, actions: PendingActions) {
    if (session.pending.isEmpty() || session.sending) return
    var confirmDiscard by remember { mutableStateOf(false) }
    Surface(color = Danger.copy(alpha = 0.10f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val mine = runCatching { JSONObject(session.pending).optString("actor") == session.actorId }.getOrDefault(false)
            Text("${pendingLabel(session.pending)} didn't reach the server", color = Danger, fontWeight = FontWeight.Bold)
            Text(
                if (mine) "Retry sends the same request again. It can't be recorded twice."
                else "It was made by a different login on this phone. That person can log in to retry it, or discard it if you're sure it failed.",
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mine) Button(enabled = !session.busy, onClick = actions.retry) { Text("Retry now") }
                TextButton(enabled = !session.busy, onClick = { confirmDiscard = true }) { Text("Discard") }
            }
        }
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this request?") },
            text = { Text("Only discard if you're sure it never went through, for example the customer left without paying. Otherwise tap Retry.") },
            confirmButton = { OutlinedButton(onClick = { confirmDiscard = false; actions.discard() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep") } }
        )
    }
}

/** Beep + vibration when a scan adds a book (or a short buzz/low tone when it can't). */
class ScanFeedback(private val tone: ToneGenerator?, private val haptic: (HapticFeedbackType) -> Unit) {
    fun success() { runCatching { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120) }; haptic(HapticFeedbackType.TextHandleMove) }
    fun error() { runCatching { tone?.startTone(ToneGenerator.TONE_PROP_NACK, 250) }; haptic(HapticFeedbackType.LongPress) }
}

@Composable
fun rememberScanFeedback(): ScanFeedback {
    val haptics = LocalHapticFeedback.current
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }
    return remember(tone) { ScanFeedback(tone) { haptics.performHapticFeedback(it) } }
}

/** Serif heading with a small gold ornament underneath (BBT devotional feel). */
@Composable
fun OrnamentTitle(text: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.headlineLarge, color = Navy)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
            Box(Modifier.width(56.dp).height(1.dp).background(Gold))
            Box(Modifier.size(6.dp).rotate(45f).background(Gold))
            Box(Modifier.width(56.dp).height(1.dp).background(Gold))
        }
    }
}

private val tileColors = listOf(
    Color(0xFF13294B) to Color(0xFF2B4C80), Color(0xFF6B1E2A) to Color(0xFF9A3442), Color(0xFF7A4A0E) to Color(0xFFB0741F),
    Color(0xFF1E4D3A) to Color(0xFF2F7556), Color(0xFF4A2463) to Color(0xFF6E3B8F), Color(0xFF8A3B12) to Color(0xFFC0612A)
)

/** Stand-in for a cover: a cloth-bound "book" with a gold frame, the title's initials and the language. Same book → same colour. */
@Composable
fun BookTile(title: String, language: String, size: Dp = 48.dp, dimmed: Boolean = false) {
    val initials = title.split(' ', '-').filter { it.isNotBlank() && it.first().isLetter() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "B" }
    val (dark, light) = if (dimmed) Color(0xFF8D8D8D) to Color(0xFFB5B5B5) else tileColors[(title.hashCode() and 0x7fffffff) % tileColors.size]
    Box(
        Modifier.size(width = size * 0.82f, height = size).clip(RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp, topStart = 2.dp, bottomStart = 2.dp))
            .background(Brush.linearGradient(listOf(light, dark))),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.align(Alignment.CenterStart).width(3.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.25f)))
        Box(Modifier.padding(3.dp).fillMaxSize().border(0.8.dp, Gold.copy(alpha = if (dimmed) 0.3f else 0.85f), RoundedCornerShape(3.dp)))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(initials, color = GoldSoft, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
            if (size >= 44.dp) Text(language.take(3).uppercase(), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Metric card with a round icon (Me tab, dashboards). */
@Composable
fun IconMetricCard(label: String, value: String, icon: ImageVector, gold: Boolean, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.5.dp, GoldSoft)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(if (gold) listOf(Saffron, SaffronDeep) else listOf(NavyMid, Navy))), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Column {
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.titleLarge, color = Navy)
            }
        }
    }
}

/** Full-width banner: green "Active shift", or the reason selling is blocked. */
@Composable
fun ShiftBanner(session: LiveSession) {
    val reason = session.shiftUnavailableReason
    val ok = reason == null
    val color = if (ok) Success else Danger
    Surface(color = color.copy(alpha = 0.10f), shape = RoundedCornerShape(12.dp), border = BorderStroke(0.5.dp, color.copy(alpha = 0.4f)), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.Info, contentDescription = null, tint = color)
            Column {
                Text(if (ok) "Active shift" else reason!!, color = color, fontWeight = FontWeight.Bold)
                if (ok) Text("Business date ${prettyDate(asBusinessDay(session.openShift?.optString("business_date")))}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
