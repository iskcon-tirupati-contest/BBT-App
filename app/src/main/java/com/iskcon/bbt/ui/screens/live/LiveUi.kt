package com.iskcon.bbt.ui.screens.live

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
import com.iskcon.bbt.ui.theme.Maroon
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

/** Maroon brand bar used at the top of every shell. */
@Composable
fun BrandBar(title: String, subtitle: String?, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(Maroon).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge)
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = GoldSoft, style = MaterialTheme.typography.bodyMedium)
        }
        trailing()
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
        "/sales/void" -> "A sale void"
        else -> "A request"
    }
}.getOrDefault("A request")

@Composable
fun PendingBanner(session: LiveSession, actions: PendingActions) {
    if (session.pending.isEmpty()) return
    var confirmDiscard by remember { mutableStateOf(false) }
    Surface(color = Danger.copy(alpha = 0.10f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${pendingLabel(session.pending)} didn't reach the server", color = Danger, fontWeight = FontWeight.Bold)
            Text("Retry sends the same request again. It can't be recorded twice.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !session.busy, onClick = actions.retry) { Text("Retry now") }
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
