package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

private enum class Period(val label: String) { Today("Today"), Yesterday("Yesterday"), Week("7 days"), Month("This month"), Custom("Custom") }

private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

/** Seller "Performance" tab: sales by date with attendance and incentive, my bills (with void), and my salary, all for a chosen period (IST). */
@Composable
fun ReportsTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var section by remember { mutableStateOf(LiveReportsBridge.initialSection) }
    LaunchedEffect(LiveReportsBridge.navTick) { section = LiveReportsBridge.initialSection }

    val today = remember { LocalDate.now(ZoneId.of("Asia/Kolkata")) }
    var period by remember { mutableStateOf(Period.Today) }
    var from by remember { mutableStateOf(today.toString()) }
    var to by remember { mutableStateOf(today.toString()) }
    fun pick(p: Period) {
        period = p
        when (p) {
            Period.Today -> { from = today.toString(); to = from }
            Period.Yesterday -> { from = today.minusDays(1).toString(); to = from }
            Period.Week -> { from = today.minusDays(6).toString(); to = today.toString() }
            Period.Month -> { from = today.withDayOfMonth(1).toString(); to = today.toString() }
            Period.Custom -> Unit
        }
    }

    var reload by remember { mutableStateOf(0) } // Performance loads its own figures; this makes it load them again
    fun load() = run {
        when (section) {
            ReportsSection.SalesHistory -> {
                session.mySales = rows(request(queryPath("/sales/mine", mapOf("from" to from, "to" to to, "locationId" to session.stallId.ifBlank { null })), session.token))
                session.saleDetail = null
            }
            ReportsSection.Performance -> reload++
            ReportsSection.Incentives -> refreshPayrollMe(session)
            ReportsSection.Returns -> Unit
        }
    }
    LaunchedEffect(section, from, to) { if (section != ReportsSection.Performance && (period != Period.Custom || (from.length == 10 && to.length == 10))) load() }

    val periodPicker: @Composable () -> Unit = {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Period.values().forEach { p -> FilterChip(selected = period == p, onClick = { pick(p) }, label = { Text(p.label) }) }
        }
        if (period == Period.Custom) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoyalDateField("From", from, { f -> from = f; if (to < f) to = f }, Modifier.weight(1f), maxDate = today)
                RoyalDateField("To", to, { t -> to = t; if (from > t) from = t }, Modifier.weight(1f), maxDate = today)
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { OrnamentTitle("My performance") }
            IconButton(enabled = !session.busy, onClick = { load() }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = Navy) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf(ReportsSection.Performance to "Performance", ReportsSection.SalesHistory to "My bills", ReportsSection.Incentives to "Salary & incentive") +
                if (session.canTakeReturns) listOf(ReportsSection.Returns to "Receipts & returns") else emptyList())
                .forEach { (s, label) -> FilterChip(selected = section == s, onClick = { section = s }, label = { Text(label) }) }
        }
        when (section) {
            ReportsSection.SalesHistory -> {
                periodPicker()
                MyReportButtons(session, from, to)
                SalesHistory(session, run, submit, refreshAll, onReload = { load() })
            }
            ReportsSection.Performance -> SellerPerformance(session, from, to, reload, periodPicker)
            ReportsSection.Incentives -> MyPayMonth(session)
            ReportsSection.Returns -> ReturnsSection(session, run, submit, refreshAll)
        }
    }
}

@Composable
private fun SalesHistory(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onReload: () -> Unit
) {
    var voidReason by remember { mutableStateOf("") }
    var confirmVoid by remember { mutableStateOf(false) }
    val live = session.mySales.filter { it.isNull("voidedAt") }
    Muted("${live.size} sales • ${formatRupees(live.sumOf { it.optLong("totalPaise") })}" +
        (session.mySales.size - live.size).let { if (it > 0) " • $it voided" else "" })
    if (session.mySales.isEmpty()) Muted("No sales in this period.")

    session.mySales.forEach { sale ->
        val id = sale.optString("id")
        val voided = !sale.isNull("voidedAt")
        val method = sale.optString("paymentMethod")
        val upi = method != "cash"
        val returned = sale.optLong("returnedPaise")
        val open = session.saleDetail?.optString("id") == id
        Card(
            Modifier.fillMaxWidth().animateContentSize().clickable {
                if (open) session.saleDetail = null
                else run { session.saleDetail = JSONObject(request("/sales/$id", session.token)); confirmVoid = false; voidReason = "" }
            },
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(0.5.dp, GoldSoft)
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RoundIcon(if (upi) Icons.Filled.QrCode2 else Icons.Filled.Payments, gold = !upi)
                    Column(Modifier.weight(1f)) {
                        Text("${when (method) { "upi" -> if (sale.optBoolean("offlineQr")) "Offline QR" else "Online"; "mixed" -> if (sale.optBoolean("offlineQr")) "Cash + Offline QR" else "Cash + Online"; "emi" -> "EMI"; else -> "Cash" }} • ${istTime(sale.optString("createdAt"))}", fontWeight = FontWeight.Medium)
                        if (sale.optLong("receiptNo") > 0) Muted("Receipt BBT-%06d".format(sale.optLong("receiptNo")))
                        if (voided) StatusChip("Voided", Tone.Bad)
                        else if (returned > 0) StatusChip("Returned ${formatRupees(returned)}", Tone.Warn)
                        if (sale.optLong("discountPaise") > 0) Muted("Discount ${formatRupees(sale.optLong("discountPaise"))}")
                    }
                    Text(
                        formatRupees(sale.optLong("totalPaise")), style = MaterialTheme.typography.titleLarge, color = if (voided) Color.Gray else Navy,
                        textDecoration = if (voided) TextDecoration.LineThrough else null
                    )
                }
                HorizontalDivider(color = GoldSoft)
                sale.optString("linesSummary").split(", ").filter { it.isNotBlank() }.forEach { Muted("• $it") }
                if (open) session.saleDetail?.let { d -> SaleActions(session, d, run, submit, refreshAll, onReload, voidReason, { voidReason = it }, confirmVoid, { confirmVoid = it }) }
            }
        }
    }
}

@Composable
private fun SaleActions(
    session: LiveSession,
    detail: JSONObject,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onReload: () -> Unit,
    voidReason: String,
    onReason: (String) -> Unit,
    confirmVoid: Boolean,
    onConfirm: (Boolean) -> Unit
) {
    var showReceipt by remember { mutableStateOf(false) }
    if (detail.optLong("discountPaise") > 0) Muted(
        "List ${formatRupees(detail.optLong("grossPaise"))} − discount ${formatRupees(detail.optLong("discountPaise"))}" +
            detail.optString("discountReason").takeIf { it.isNotBlank() && it != "null" }?.let { " ($it)" }.orEmpty()
    )
    val free = detail.optJSONArray("offers")
    if (free != null && free.length() > 0) Muted("Free: " + (0 until free.length()).joinToString(", ") { i -> free.getJSONObject(i).let { "${it.optString("title")} × ${it.optInt("quantity")}" } })
    if (detail.optLong("donationPaise") > 0) Muted("Includes donation ${formatRupees(detail.optLong("donationPaise"))}")
    detail.optString("customerName").takeIf { it.isNotBlank() && it != "null" }?.let { Muted("Customer: $it") }
    val pays = detail.optJSONArray("payments")
    if (pays != null && pays.length() > 1) Muted((0 until pays.length()).joinToString(" + ") { i ->
        pays.getJSONObject(i).let { "${it.optString("method").uppercase()} ${formatRupees(it.optLong("amountPaise"))}" }
    })
    if (detail.optLong("returnedPaise") > 0) Muted("Returned so far: ${formatRupees(detail.optLong("returnedPaise"))}")
    OutlinedButton(onClick = { showReceipt = true }) { Text("Receipt") }
    if (showReceipt) ReceiptDialog(session, detail.optString("id"), onDismiss = { showReceipt = false })
    when {
        detail.optLong("returnedPaise") > 0 && detail.isNull("voidedAt") -> Muted("Some books were returned, so this sale can't be voided.")
        !detail.isNull("voidedAt") -> Text("Voided ${istTime(detail.optString("voidedAt"))}: ${detail.optString("voidReason")}", color = Danger)
        !saleShiftOpen(session, detail.optString("shiftId")) -> Muted("Shift closed: this sale can no longer be voided.")
        !confirmVoid -> OutlinedButton(onClick = { onConfirm(true) }) { Text("Void this sale") }
        else -> {
            Text(
                "Books go back into stall stock. Return ${formatRupees(detail.optLong("totalPaise"))} to the customer " +
                    when (detail.optString("paymentMethod")) { "upi" -> "by UPI refund."; "mixed" -> "the way it was paid (cash part in cash, UPI part by UPI refund)."; else -> "in cash." },
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedTextField(voidReason, { onReason(it.take(500)) }, label = { Text("Reason (wrong book, customer cancelled…)") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !session.busy && session.pending.isEmpty() && voidReason.isNotBlank(), onClick = {
                    val saleId = detail.optString("id")
                    val body = JSONObject().put("requestId", newRequestId()).put("saleId", saleId).put("reason", voidReason.trim())
                    run {
                        val r = submit("/sales/void", body)
                        session.message = "Sale voided. Refund ${formatRupees(r.optLong("refundPaise"))} (${r.optString("method")})"
                        onConfirm(false); onReason("")
                        session.saleDetail = null
                        refreshAll()
                        onReload()
                    }
                }) { Text("Confirm void") }
                TextButton(onClick = { onConfirm(false) }) { Text("Cancel") }
            }
        }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, gold: Boolean) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(if (gold) Gold else Navy), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/** A sale can be voided only while its shift is still open. */
private fun saleShiftOpen(session: LiveSession, shiftId: String): Boolean {
    if (shiftId.isBlank() || shiftId == "null") return false
    if (session.shifts.any { it.optString("id") == shiftId && it.optString("status") == "open" }) return true
    val d = session.dashboard ?: return false
    return d.optString("shiftId") == shiftId && d.optString("shiftStatus") == "open"
}
