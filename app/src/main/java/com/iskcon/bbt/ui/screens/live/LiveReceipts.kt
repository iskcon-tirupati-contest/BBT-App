package com.iskcon.bbt.ui.screens.live

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONArray
import org.json.JSONObject

/** Opens the phone's share menu with the receipt text. */
private fun shareReceipt(context: android.content.Context, receipt: JSONObject) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "BBT receipt ${receipt.optString("receiptLabel")}")
        .putExtra(Intent.EXTRA_TEXT, receipt.optString("text"))
    context.startActivity(Intent.createChooser(send, "Share receipt"))
}

/** Opens a WhatsApp chat with the customer, receipt typed in; the seller presses send. */
private fun whatsappReceipt(context: android.content.Context, phone: String, receipt: JSONObject): Boolean = runCatching {
    val uri = android.net.Uri.parse("https://wa.me/91$phone?text=" + android.net.Uri.encode(receipt.optString("text")))
    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
}.isSuccess

/** Success screens: share the receipt, straight to the customer's WhatsApp when a mobile number was taken. */
@Composable
fun ShareReceiptButtons(session: LiveSession, saleId: String) {
    val context = LocalContext.current
    var receipt by remember(saleId) { mutableStateOf<JSONObject?>(null) }
    var error by remember(saleId) { mutableStateOf("") }
    var tries by remember(saleId) { mutableStateOf(0) }
    LaunchedEffect(saleId, tries) {
        error = ""
        try { receipt = JSONObject(request("/sales/$saleId/receipt", session.token)) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "Could not load the receipt" }
    }
    val r = receipt
    val phone = r?.optString("customerPhone")?.takeIf { it.length == 10 }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (error.isNotEmpty()) {
            Text(error, color = Danger)
            OutlinedButton(onClick = { tries++ }, modifier = Modifier.fillMaxWidth()) { Text("Load receipt again") }
        } else {
            if (r != null && phone != null) Button(
                onClick = { if (!whatsappReceipt(context, phone, r)) shareReceipt(context, r) },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Success),
                modifier = Modifier.fillMaxWidth()
            ) { Text("WhatsApp to $phone") }
            OutlinedButton(enabled = r != null, onClick = { r?.let { shareReceipt(context, it) } }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Share, contentDescription = null); Text(if (r == null) "  Preparing receipt…" else "  Share receipt")
            }
        }
    }
}

/** Shows the server's receipt text in a paper-style card, with Share (WhatsApp, SMS, a Bluetooth printer app…). */
@Composable
fun ReceiptDialog(session: LiveSession, saleId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var receipt by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(saleId) {
        try { receipt = JSONObject(request("/sales/$saleId/receipt", session.token)) }
        catch (e: Exception) { error = e.message ?: "Could not load the receipt" }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(receipt?.optString("receiptLabel") ?: "Receipt") },
        text = {
            when {
                error.isNotEmpty() -> Text(error, color = Danger)
                receipt == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else -> ReceiptPaper(receipt!!.optString("text"))
            }
        },
        confirmButton = {
            Button(enabled = receipt != null, onClick = { receipt?.let { shareReceipt(context, it) } }) { Icon(Icons.Filled.Share, contentDescription = null); Text("  Share") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun ReceiptPaper(text: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFFDF7)), border = BorderStroke(0.8.dp, GoldSoft), shape = RoundedCornerShape(6.dp)) {
        Box(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp)) {
            Text(text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp, color = Color(0xFF222222))
        }
    }
}

/**
 * Stall manager: find a sale by the receipt number, show it, and take a part return
 * (choose how many of each book come back, refund by cash or UPI, reason).
 */
@Composable
fun ReturnsSection(session: LiveSession, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, refreshAll: suspend () -> Unit, startWith: String? = null) {
    var number by remember { mutableStateOf("") }
    var sale by remember { mutableStateOf<JSONObject?>(null) }
    val back = remember { mutableStateMapOf<String, Int>() }
    var method by remember { mutableStateOf("cash") }
    var reason by remember { mutableStateOf("") }

    fun load(no: String) = run {
        sale = JSONObject(request("/sales/by-receipt/${no.trim()}", session.token))
        back.clear(); reason = ""; method = "cash"
    }

    LaunchedEffect(startWith) { if (startWith != null) load(startWith) }
    if (startWith == null) Muted("Customer returning books? Enter the number on their receipt (for example BBT-000123 or 123).")
    if (startWith == null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(number, { number = it.take(20) }, label = { Text("Receipt number") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), modifier = Modifier.weight(1f))
        Button(enabled = number.isNotBlank() && !session.busy, onClick = { load(number) }) { Text("Find") }
    }
    val s = sale ?: return
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.5.dp, GoldSoft)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${s.optString("receiptLabel")} • ${istTime(s.optString("createdAt"))}", fontWeight = FontWeight.Bold, color = Navy)
            Muted("${s.optString("locationName")} • ${s.optString("seller")} • paid ${s.optString("paymentMethod").uppercase()} ${formatRupees(s.optLong("totalPaise"))}" +
                if (s.optLong("returnedPaise") > 0) " • already refunded ${formatRupees(s.optLong("returnedPaise"))}" else "")
            if (!s.isNull("voidedAt")) { Text("This sale was cancelled (voided). Nothing to return.", color = Danger); return@Column }
            HorizontalDivider(color = GoldSoft)
            val lines = s.optJSONArray("lines") ?: JSONArray()
            for (i in 0 until lines.length()) {
                val l = lines.getJSONObject(i)
                val id = l.optString("bookId")
                val left = l.optInt("quantity") - l.optInt("returnedQty")
                val n = back[id] ?: 0
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(l.optString("title"), maxLines = 2)
                        Muted("Sold ${l.optInt("quantity")} × ${formatRupees(l.optLong("pricePaise"))}" + if (l.optInt("returnedQty") > 0) " • returned ${l.optInt("returnedQty")}" else "")
                    }
                    TextButton(enabled = n > 0, onClick = { back[id] = n - 1 }) { Text("−") }
                    Text("$n", modifier = Modifier.width(24.dp), fontWeight = FontWeight.Bold)
                    TextButton(enabled = n < left, onClick = { back[id] = n + 1 }) { Text("+") }
                }
            }
            val refund = (0 until lines.length()).sumOf { i -> lines.getJSONObject(i).let { (back[it.optString("bookId")] ?: 0) * it.optLong("basePricePaise", it.optLong("pricePaise")) } }
            HorizontalDivider(color = GoldSoft)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Refund by", modifier = Modifier.weight(1f))
                RoyalChip("Cash", method == "cash") { method = "cash" }
                RoyalChip("UPI", method == "upi") { method = "upi" }
            }
            OutlinedTextField(reason, { reason = it.take(500) }, label = { Text("Reason (damaged, duplicate, wrong language…)") }, modifier = Modifier.fillMaxWidth())
            // The money comes out of the shift that is open now at the stall where the book was sold.
            val shift = session.shifts.firstOrNull { it.optString("location_id") == s.optString("locationId") && it.optString("status") == "open" }
            if (shift == null) Text("Open a shift at ${s.optString("locationName")} to take a return (the refund comes from today's money).", color = Danger)
            SaffronButton(
                "Refund ${formatRupees(refund)}", enabled = refund > 0 && reason.isNotBlank() && shift != null && !session.busy && session.pending.isEmpty(),
                onClick = {
                    val ln = JSONArray()
                    back.filterValues { it > 0 }.forEach { (book, q) -> ln.put(JSONObject().put("bookId", book).put("quantity", q)) }
                    val body = JSONObject().put("requestId", newRequestId()).put("saleId", s.optString("id")).put("shiftId", shift!!.optString("id"))
                        .put("lines", ln).put("refundMethod", method).put("reason", reason.trim())
                    run {
                        val r = submit("/returns", body)
                        refreshAll()
                        sale = JSONObject(request("/sales/${s.optString("id")}/receipt", session.token))
                        back.clear(); reason = ""
                        session.message = "Return recorded. Give back ${formatRupees(r.optLong("refundPaise"))} by ${r.optString("refundMethod").uppercase()}."
                    }
                }, icon = null
            )
            if (session.isSuperAdmin) VoidBill(session, s, run, submit) { refreshAll(); sale = JSONObject(request("/sales/${s.optString("id")}/receipt", session.token)) }
            if (s.has("text")) {
                var show by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { show = !show }) { Text(if (show) "Hide receipt" else "Show receipt") }
                if (show) ReceiptPaper(s.optString("text"))
            }
        }
    }
}
