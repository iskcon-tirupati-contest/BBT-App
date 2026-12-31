package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONArray
import org.json.JSONObject

/*
 * What the super admin can do for someone else: open or close a stall's shift, and look up any bill
 * to void it or take books back. The web admin has the same in Allocate and Reports.
 */

/** "Open" or "Close" next to a stall on the attendance board. [r] is any attendance row of the shift. */
@Composable
internal fun ShiftSwitchPill(session: LiveSession, r: JSONObject, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, onDone: suspend () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    val status = r.optString("shiftStatus")
    when {
        status == "closed" -> RoyalTag("Shift closed", Muted2)
        !session.isSuperAdmin -> if (status == "open") RoyalTag("Shift open", Success)
        status == "open" -> IconPill(Icons.Filled.Lock, "Close shift", Danger, enabled = !session.busy) { session.message = ""; asking = true }
        status == "scheduled" -> IconPill(Icons.Filled.LockOpen, "Open shift", enabled = !session.busy) { session.message = ""; asking = true }
    }
    if (asking) {
        if (status == "open") CloseShiftDialog(session, r, run, submit, onDone) { asking = false }
        else OpenShiftDialog(session, r, run, submit, onDone) { asking = false }
    }
}

@Composable
private fun OpenShiftDialog(session: LiveSession, r: JSONObject, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, onDone: suspend () -> Unit, onClose: () -> Unit) {
    val stall = r.optString("locationName")
    RoyalDialog("Open the shift", stall, onClose, "Open shift", confirmEnabled = !session.busy && session.pending.isEmpty(), onConfirm = {
        run {
            submit("/shifts/open", JSONObject().put("requestId", newRequestId()).put("shiftId", r.optString("shiftId")))
            onClose(); onDone()
            session.message = "Shift opened at $stall"
        }
    }) {
        Text("${clockText(r.optString("startsAt"))} to ${clockText(r.optString("endsAt"))}", color = Navy, fontWeight = FontWeight.SemiBold)
        Muted("Normally the staff open their own shift with a photo at the stall. Use this only if needed.")
        if (session.message.isNotEmpty()) Text(session.message, color = Danger, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CloseShiftDialog(session: LiveSession, r: JSONObject, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, onDone: suspend () -> Unit, onClose: () -> Unit) {
    val stall = r.optString("locationName")
    val shiftId = r.optString("shiftId")
    var expected by remember { mutableStateOf<JSONObject?>(null) }
    var cash by remember { mutableStateOf("") }
    var upi by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    LaunchedEffect(shiftId) { runCatching { JSONObject(request("/attendance/expected/$shiftId", session.token)) }.onSuccess { expected = it } }
    val cashPaise = rupeesToPaise(cash)
    val upiPaise = rupeesToPaise(upi)
    fun digits(v: String) = v.filter { it.isDigit() || it == '.' }
    RoyalDialog("Close the shift", stall, onClose, "Close shift", confirmEnabled = cashPaise != null && upiPaise != null && !session.busy && session.pending.isEmpty(), onConfirm = {
        run {
            submit("/shifts/close", JSONObject().put("requestId", newRequestId()).put("shiftId", shiftId)
                .put("countedCashPaise", cashPaise).put("declaredUpiPaise", upiPaise).apply { if (notes.isNotBlank()) put("notes", notes.trim()) })
            onClose(); onDone()
            session.message = "Shift closed at $stall"
        }
    }) {
        Muted("For when the staff cannot close it themselves. Everyone still on duty is marked out now.")
        expected?.let {
            KeyValue("Cash expected", formatRupees(it.optLong("expectedCashPaise")))
            KeyValue("UPI expected", formatRupees(it.optLong("expectedUpiPaise")))
            if (it.optLong("expectedOfflinePaise") > 0) KeyValue("of it, Offline QR", formatRupees(it.optLong("expectedOfflinePaise")))
        }
        RoyalField(cash, { cash = digits(it) }, "Cash counted (₹)", keyboard = KeyboardType.Decimal)
        RoyalField(upi, { upi = digits(it) }, "UPI received (₹)", keyboard = KeyboardType.Decimal)
        expected?.let { x ->
            val off = (cashPaise ?: return@let) - x.optLong("expectedCashPaise")
            if (off != 0L) Text(if (off < 0) "Cash is ${formatRupees(-off)} short" else "Cash is ${formatRupees(off)} more", color = Danger, style = MaterialTheme.typography.bodySmall)
        }
        RoyalField(notes, { notes = it.take(500) }, "Note (optional)")
        if (session.message.isNotEmpty()) Text(session.message, color = Danger, style = MaterialTheme.typography.bodySmall)
    }
}

/** Report "Bills": the latest bills of all stalls. Tap one, or type its number, to take books back or void it. */
@Composable
internal fun BillsReport(session: LiveSession, rows: List<JSONObject>, number: String?, onOpen: (String?) -> Unit, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, refreshAll: suspend () -> Unit) {
    if (number != null) {
        MoreBackRow("Bill", { onOpen(null) })
        ReturnsSection(session, run, submit, refreshAll, startWith = number)
        return
    }
    ReturnsSection(session, run, submit, refreshAll)
    if (rows.isEmpty()) { RoyalEmpty(Icons.AutoMirrored.Filled.ReceiptLong, "No bills yet"); return }
    SectionTitle("Latest bills")
    rows.forEach { s ->
        val staff = session.staff.firstOrNull { it.optString("id") == s.optString("seller_id") }
        RoyalCard(padding = 12, onClick = { session.message = ""; onOpen(s.optString("receipt_no")) }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("#${s.optString("receipt_no")} • ${session.locationName(s.optString("location_id"))}", color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Muted("${istTime(s.optString("created_at"))} • ${staff?.let { staffLabel(it) } ?: "—"} • ${payLabel(s)}")
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(formatRupees(s.optLong("total_paise")), color = Navy, fontWeight = FontWeight.Bold)
                    if (!s.isNull("voided_at")) RoyalTag("Voided", Danger)
                }
            }
        }
    }
}

/** Voids a whole bill while its shift is still open. */
@Composable
internal fun VoidBill(session: LiveSession, sale: JSONObject, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, onDone: suspend () -> Unit) {
    if (!sale.isNull("voidedAt") || sale.optLong("returnedPaise") > 0) return
    if (session.shifts.none { it.optString("id") == sale.optString("shiftId") && it.optString("status") == "open" }) {
        Muted("The shift of this bill is closed, so it can no longer be voided. Take the books back as a return.")
        return
    }
    var asking by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }
    IconPill(Icons.AutoMirrored.Filled.ReceiptLong, "Void the whole bill", Danger, enabled = !session.busy) { session.message = ""; asking = true }
    if (asking) RoyalDialog("Void bill", sale.optString("receiptLabel"), { asking = false }, "Void bill", confirmEnabled = reason.isNotBlank() && !session.busy && session.pending.isEmpty(), onConfirm = {
        run {
            val r = submit("/sales/void", JSONObject().put("requestId", newRequestId()).put("saleId", sale.optString("id")).put("reason", reason.trim()))
            asking = false
            onDone()
            session.message = "Bill voided. Refund ${formatRupees(r.optLong("refundPaise"))} (${r.optString("method")})"
        }
    }) {
        Muted("The books go back to the stall. Give ${formatRupees(sale.optLong("totalPaise"))} back to the customer.")
        RoyalField(reason, { reason = it.take(500) }, "Reason")
        if (session.message.isNotEmpty()) Text(session.message, color = Danger, style = MaterialTheme.typography.bodySmall)
    }
}

/** How a bill was paid, from the bills list. */
private fun payLabel(s: JSONObject): String {
    val upi = if (s.optBoolean("offline_qr")) "Offline QR" else "Online"
    return when (s.optString("payment_method")) { "upi" -> upi; "mixed" -> "Cash + $upi"; "emi" -> "EMI"; else -> "Cash" }
}
