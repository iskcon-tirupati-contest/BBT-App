package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import kotlinx.coroutines.launch
import org.json.JSONObject

/* More time on a shift: the worker asks on the shift card, the super admin answers in Allocate. */

/** "1 h 30 min" */
internal fun minutesText(m: Int): String = listOf(if (m >= 60) "${m / 60} h" else "", if (m % 60 > 0 || m == 0) "${m % 60} min" else "").filter { it.isNotEmpty() }.joinToString(" ")

private val CHOICES = listOf(30, 60, 90, 120, 180)

/** The request line on the worker's shift card (dark background). */
@Composable
internal fun ExtensionLine(session: LiveSession, s: JSONObject) {
    val e = s.optJSONObject("extension")
    var asking by remember { mutableStateOf(false) }
    when (e?.optString("status")) {
        "pending" -> Text("You asked for ${minutesText(e.optInt("minutes"))} more. Waiting for the admin.", color = GoldSoft, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        "approved" -> Text("Extra time approved: ${minutesText(s.optInt("approvedMinutes"))}. Close the shift when you finish.", color = Color(0xFF7BE0A4), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        "declined" -> Text("Extra time was not approved." + e.clean("note").let { if (it.isEmpty()) "" else " $it" }, color = Color(0xFFFFC2C2), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
    }
    if (e?.optString("status") != "pending") TextButton(enabled = !session.busy, onClick = { session.message = ""; asking = true }) { Text("Ask for more time", color = GoldSoft, fontWeight = FontWeight.Bold) }
    if (asking) AskDialog(session, s) { asking = false }
}

@Composable
internal fun AskDialog(session: LiveSession, s: JSONObject, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val requestId = remember { newRequestId() }
    var minutes by remember { mutableIntStateOf(60) }
    var reason by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    RoyalDialog("Ask for more time", s.optString("locationName"), onClose, "Send request", confirmEnabled = !busy, onConfirm = {
        busy = true; error = ""
        scope.launch {
            try {
                request("/me/extensions", session.token, JSONObject().put("requestId", requestId).put("shiftId", s.optString("shiftId")).put("minutes", minutes).apply { if (reason.isNotBlank()) put("reason", reason.trim()) })
                runCatching { refreshAttendance(session) }
                session.message = "Request sent to the admin"
                onClose()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { error = e.message ?: "Connection failed" }
            busy = false
        }
    }) {
        Text("How much longer do you want to work after ${clockText(s.optString("endsAt"))}?", color = Navy)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { CHOICES.forEach { m -> AdminChip(minutesText(m), minutes == m) { minutes = m } } }
        RoyalField(reason, { reason = it.take(300) }, "Reason (optional)")
        if (error.isNotEmpty()) Text(error, color = Danger, style = MaterialTheme.typography.bodySmall)
    }
}

/** Waiting requests, for the super admin. Nothing is shown when nobody waits. */
@Composable
internal fun ExtensionInbox(session: LiveSession, run: (suspend () -> Unit) -> Unit, modifier: Modifier = Modifier) {
    if (session.extensions.isEmpty()) return
    fun decide(e: JSONObject, yes: Boolean, minutes: Int) = run {
        request("/extensions/decide", session.token, JSONObject().put("requestId", newRequestId()).put("extensionId", e.optString("id")).put("approve", yes).apply { if (yes) put("minutes", minutes) })
        session.message = if (yes) "Approved ${minutesText(minutes)} for ${e.optString("staffName")}" else "Request declined"
        session.extensions = rows(request("/extensions?status=pending", session.token))
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Asking for more time")
        session.extensions.forEach { e ->
            val asked = e.optInt("minutes")
            var minutes by remember(e.optString("id")) { mutableIntStateOf(asked) }
            RoyalCard(padding = 12) {
                Text("${e.optString("staffName")} • ${e.optString("locationName")}", color = Navy, fontWeight = FontWeight.Bold)
                Muted("Asks for ${minutesText(asked)} after ${clockText(e.optString("endsAt"))}, ${prettyDate(e.optString("businessDate"))}" + e.clean("reason").let { if (it.isEmpty()) "" else ". $it" })
                Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (CHOICES + asked).distinct().sorted().filter { it <= asked }.forEach { m -> AdminChip(minutesText(m), minutes == m) { minutes = m } }
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GoldPill("Approve ${minutesText(minutes)}", enabled = !session.busy) { decide(e, true, minutes) }
                    TextButton(enabled = !session.busy, onClick = { decide(e, false, minutes) }) { Text("Decline", color = Danger) }
                }
            }
        }
    }
}
