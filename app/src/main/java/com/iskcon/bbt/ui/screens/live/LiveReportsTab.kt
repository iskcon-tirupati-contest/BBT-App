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
import androidx.compose.foundation.shape.RoundedCornerShape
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

/** The dates a page shows, with the chips to choose them (IST). */
private class PeriodState(val today: LocalDate) {
    var period by mutableStateOf(Period.Today)
    var from by mutableStateOf(today.toString())
    var to by mutableStateOf(today.toString())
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
}

@Composable
private fun PeriodPicker(s: PeriodState) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Period.values().forEach { p -> FilterChip(selected = s.period == p, onClick = { s.pick(p) }, label = { Text(p.label) }) }
    }
    if (s.period == Period.Custom) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RoyalDateField("From", s.from, { f -> s.from = f; if (s.to < f) s.to = f }, Modifier.weight(1f), maxDate = s.today)
        RoyalDateField("To", s.to, { t -> s.to = t; if (s.from > t) s.from = t }, Modifier.weight(1f), maxDate = s.today)
    }
}

/** My performance and my earnings, opened from My page. */
@Composable
fun ReportsTab(session: LiveSession, run: (suspend () -> Unit) -> Unit) {
    var section by remember { mutableStateOf(LiveReportsBridge.initialSection) }
    LaunchedEffect(LiveReportsBridge.navTick) { section = LiveReportsBridge.initialSection }
    val dates = remember { PeriodState(todayIst()) }
    var reload by remember { mutableStateOf(0) } // Performance loads its own figures; this makes it load them again
    LaunchedEffect(section) { if (section == ReportsSection.Incentives) run { refreshPayrollMe(session) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ReportsSection.Performance to "Performance", ReportsSection.Incentives to "Salary & incentive")
                    .forEach { (s, label) -> FilterChip(selected = section == s, onClick = { section = s }, label = { Text(label) }) }
            }
            IconButton(enabled = !session.busy, onClick = { if (section == ReportsSection.Performance) reload++ else run { refreshPayrollMe(session) } }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = Navy) }
        }
        when (section) {
            ReportsSection.Performance -> SellerPerformance(session, dates.from, dates.to, reload) { PeriodPicker(dates) }
            ReportsSection.Incentives -> MyPayMonth(session)
        }
    }
}

/** Every bill of mine in [from]..[to]: the server gives at most 500 at a time. */
private suspend fun myBills(session: LiveSession, from: String, to: String): List<JSONObject> {
    val all = mutableListOf<JSONObject>()
    do {
        val page = rows(request(queryPath("/sales/mine", mapOf("from" to from, "to" to to, "locationId" to session.stallId.ifBlank { null }, "limit" to "500", "offset" to "${all.size}")), session.token))
        all += page
    } while (page.size == 500 && all.size < 5000)
    return all
}

/** Bills: my sales with the cash, online and offline money. Tap a bill to send its receipt, take a return or void it. */
@Composable
fun BillsTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    val dates = remember { PeriodState(todayIst()) }
    var loading by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    var finding by remember { mutableStateOf(false) }
    val waiting = OfflineStore.unsent(session).size
    // Loads by itself, also when a sale that was still on the phone has reached the server.
    LaunchedEffect(dates.from, dates.to, session.stallId, waiting, reload) {
        loading = true
        try { session.mySales = myBills(session, dates.from, dates.to); problem = "" }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { problem = e.message ?: "Could not load the bills" }
        loading = false
    }
    val live = session.mySales.filter { it.isNull("voidedAt") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PeriodPicker(dates)
        val total = live.sumOf { it.optLong("totalPaise") }
        val cash = live.sumOf { it.optLong("cashPaise") }
        val offline = live.sumOf { it.optLong("offlinePaise") }
        val returned = live.sumOf { it.optLong("returnedPaise") }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Navy).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(formatRupees(total), color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("${live.size} ${if (live.size == 1) "bill" else "bills"}" + if (returned > 0) ", ${formatRupees(returned)} returned" else "", color = GoldSoft, style = MaterialTheme.typography.bodyMedium)
            }
            Column(horizontalAlignment = Alignment.End) {
                listOf("Cash" to cash, "Online" to total - cash - offline, "Offline" to offline).forEach { (l, v) -> Text("$l ${formatRupees(v)}", color = Color.White, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (waiting > 0) Muted(if (waiting == 1) "1 more sale is on its way from this phone" else "$waiting more sales are on their way from this phone")
        if (problem.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(problem, color = Danger, modifier = Modifier.weight(1f))
            TextButton(onClick = { reload++ }) { Text("Try again") }
        } else if (session.mySales.isEmpty()) Muted(if (loading) "Loading the bills…" else "No bills in these dates")
        BillList(session, run, submit, refreshAll) { reload++ }
        if (session.canTakeReturns) {
            OutlinedButton(onClick = { finding = !finding }, modifier = Modifier.fillMaxWidth()) { Text(if (finding) "Close" else "Return from another seller's bill") }
            if (finding) ReturnsSection(session, run, submit, refreshAll)
        }
        MyReportButtons(session, dates.from, dates.to)
    }
}

@Composable
private fun BillList(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onReload: () -> Unit
) {
    var voidReason by remember { mutableStateOf("") }
    var confirmVoid by remember { mutableStateOf(false) }
    if (session.mySales.isNotEmpty()) Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.5.dp, GoldSoft)) {
        session.mySales.forEachIndexed { i, sale ->
            val id = sale.optString("id")
            val voided = !sale.isNull("voidedAt")
            val method = sale.optString("paymentMethod")
            val returned = sale.optLong("returnedPaise")
            val open = session.saleDetail?.optString("id") == id
            val lines = sale.optString("linesSummary").split(", ").filter { it.isNotBlank() }
            if (i > 0) HorizontalDivider(color = GoldSoft.copy(alpha = 0.6f))
            Column(Modifier.fillMaxWidth().clickable {
                if (open) session.saleDetail = null
                else run { session.saleDetail = JSONObject(request("/sales/$id", session.token)); confirmVoid = false; voidReason = "" }
            }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(lines.firstOrNull().orEmpty() + if (lines.size > 1) " + ${lines.size - 1} more" else "", color = Navy, fontWeight = FontWeight.SemiBold)
                        Muted("${when (method) { "upi" -> if (sale.optBoolean("offlineQr")) "Offline" else "Online"; "mixed" -> if (sale.optBoolean("offlineQr")) "Cash + offline" else "Cash + online"; "emi" -> "EMI"; else -> "Cash" }}, ${istTime(sale.optString("createdAt"))}")
                    }
                    Text(
                        formatRupees(sale.optLong("totalPaise")), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = if (voided) Color.Gray else Navy,
                        textDecoration = if (voided) TextDecoration.LineThrough else null
                    )
                }
                if (voided) StatusChip("Voided", Tone.Bad)
                else if (returned > 0) StatusChip("Returned ${formatRupees(returned)}", Tone.Warn)
                if (open) {
                    if (sale.optLong("receiptNo") > 0) Muted("Receipt BBT-%06d".format(sale.optLong("receiptNo")))
                    if (lines.size > 1) lines.forEach { Muted("• $it") }
                    session.saleDetail?.let { d -> SaleActions(session, d, run, submit, refreshAll, onReload, voidReason, { voidReason = it }, confirmVoid, { confirmVoid = it }) }
                }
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
    var returning by remember { mutableStateOf(false) }
    val canReturn = session.canTakeReturns && detail.isNull("voidedAt") && detail.optLong("receiptNo") > 0
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { showReceipt = true }) { Text("Send receipt") }
        if (canReturn) OutlinedButton(onClick = { returning = !returning }) { Text(if (returning) "Close return" else "Take return") }
    }
    if (showReceipt) RoyalDialog("Sale", "Receipt", { showReceipt = false }, dismiss = "Close") { ShareReceiptButtons(session, detail.optString("id")) }
    if (returning && canReturn) ReturnsSection(session, run, submit, { refreshAll(); onReload() }, startWith = detail.optString("receiptNo"))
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

/** A sale can be voided only while its shift is still open. */
private fun saleShiftOpen(session: LiveSession, shiftId: String): Boolean {
    if (shiftId.isBlank() || shiftId == "null") return false
    if (session.shifts.any { it.optString("id") == shiftId && it.optString("status") == "open" }) return true
    val d = session.dashboard ?: return false
    return d.optString("shiftId") == shiftId && d.optString("shiftStatus") == "open"
}
