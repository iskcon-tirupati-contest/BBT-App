package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.ShoppingBag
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

/** Seller "Sales" tab: my sales (with void), my performance and my incentives, all for a chosen period (IST). */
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

    fun load() = run {
        when (section) {
            ReportsSection.SalesHistory -> {
                session.mySales = rows(request(queryPath("/sales/mine", mapOf("from" to from, "to" to to, "locationId" to session.stallId.ifBlank { null })), session.token))
                session.saleDetail = null
            }
            ReportsSection.Performance ->
                session.performance = JSONObject(request(queryPath("/reports/seller-performance", mapOf("from" to from, "to" to to)), session.token))
            ReportsSection.Incentives -> session.incentives = rows(request("/incentives", session.token))
            ReportsSection.Returns -> Unit
        }
    }
    LaunchedEffect(section, from, to) { if (period != Period.Custom || (from.length == 10 && to.length == 10)) load() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { OrnamentTitle("Sales") }
            IconButton(enabled = !session.busy, onClick = { load() }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = Navy) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf(ReportsSection.SalesHistory to "My sales", ReportsSection.Performance to "Performance", ReportsSection.Incentives to "Incentives") +
                if (session.canTakeReturns) listOf(ReportsSection.Returns to "Receipts & returns") else emptyList())
                .forEach { (s, label) -> FilterChip(selected = section == s, onClick = { section = s }, label = { Text(label) }) }
        }
        if (section == ReportsSection.SalesHistory || section == ReportsSection.Performance) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Period.values().forEach { p -> FilterChip(selected = period == p, onClick = { pick(p) }, label = { Text(p.label) }) }
            }
            if (period == Period.Custom) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(from, { from = it.take(10) }, label = { Text("From (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(to, { to = it.take(10) }, label = { Text("To") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        }
        when (section) {
            ReportsSection.SalesHistory -> SalesHistory(session, run, submit, refreshAll, onReload = { load() })
            ReportsSection.Performance -> Performance(session.performance)
            ReportsSection.Incentives -> Incentives(session)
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
                        Text("${when (method) { "upi" -> "UPI"; "mixed" -> "Cash + UPI"; else -> "Cash" }} • ${istTime(sale.optString("createdAt"))}", fontWeight = FontWeight.Medium)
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

@Composable
private fun Performance(perf: JSONObject?) {
    if (perf == null) { Muted("Loading…"); return }
    val t = perf.optJSONObject("totals") ?: JSONObject()
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.5.dp, GoldSoft)) {
        Column(Modifier.padding(12.dp)) {
            listOf(
                Triple(Icons.Filled.ShoppingBag, "Sales I recorded", formatRupees(t.optLong("personalRecordedPaise"))),
                Triple(Icons.AutoMirrored.Filled.ReceiptLong, "Number of sales", t.optInt("txnCount").toString()),
                Triple(Icons.AutoMirrored.Filled.MenuBook, "Books distributed", t.optInt("booksDistributed").toString()),
                Triple(Icons.Filled.Groups, "Team sales in my shifts", formatRupees(t.optLong("assignedShiftSalesPaise"))),
                Triple(Icons.Filled.PieChart, "My share of team sales", formatRupees(t.optLong("allocatedCreditPaise"))),
                Triple(Icons.Filled.Percent, "Incentive rate", "%.2f%%".format(t.optDouble("ratePercent", 0.0))),
                Triple(Icons.Filled.Schedule, "Incentive (shift still open)", formatRupees(t.optLong("estimatedIncentivePaise"))),
                Triple(Icons.Filled.CardGiftcard, "Incentive (shift closed)", formatRupees(t.optLong("finalIncentivePaise"))),
                Triple(Icons.Filled.CheckCircle, "Incentive (approved)", formatRupees(t.optLong("approvedIncentivePaise")))
            ).forEachIndexed { i, (icon, label, value) ->
                if (i > 0) HorizontalDivider(color = GoldSoft.copy(alpha = 0.6f))
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(icon, contentDescription = null, tint = Navy, modifier = Modifier.size(20.dp))
                    Text(label, modifier = Modifier.weight(1f))
                    Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    val days = perf.optJSONArray("daily").objects()
    if (days.isEmpty()) return
    SectionTitle("Daily")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(Navy)); Muted("I recorded")
        Box(Modifier.size(10.dp).background(Gold)); Muted("Team in my shifts")
    }
    val mine = days.map { it.optLong("personalRecordedPaise") }
    val team = days.map { it.optLong("assignedShiftSalesPaise") }
    val max = (mine + team).maxOrNull()?.coerceAtLeast(1L) ?: 1L
    Canvas(Modifier.fillMaxWidth().height(140.dp)) {
        val slot = size.width / days.size
        val bar = (slot * 0.32f).coerceAtMost(28f)
        days.indices.forEach { i ->
            val x = i * slot + slot / 2
            val h1 = mine[i].toFloat() / max * size.height
            val h2 = team[i].toFloat() / max * size.height
            drawRect(Navy, topLeft = Offset(x - bar - 1f, size.height - h1), size = Size(bar, h1))
            drawRect(Gold, topLeft = Offset(x + 1f, size.height - h2), size = Size(bar, h2))
        }
        drawLine(GoldSoft, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2f)
    }
    Row(Modifier.fillMaxWidth()) {
        days.forEach { d -> Text(d.optString("day").takeLast(2), modifier = Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall) }
    }
}

@Composable
private fun Incentives(session: LiveSession) {
    val mine = session.incentives.filter { it.optString("staff_id") == session.actorId }
    if (mine.isEmpty()) { Muted("No incentives yet. They appear when a shift you worked is closed."); return }
    Muted("Approved total ${formatRupees(mine.filter { !it.isNull("approved_at") }.sumOf { it.optLong("incentive_paise") })}")
    mine.forEach { r ->
        val approved = !r.isNull("approved_at")
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.5.dp, GoldSoft)) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RoundIcon(Icons.Filled.CardGiftcard, gold = true)
                Column(Modifier.weight(1f)) {
                    Text(r.optString("business_date").take(10), fontWeight = FontWeight.Medium)
                    Muted("Share of sales ${formatRupees(r.optLong("sales_credit_paise"))} • rate ${"%.2f".format(r.optInt("rate_bps") / 100.0)}%")
                    StatusChip(if (approved) "Approved" else "Awaiting approval", if (approved) Tone.Good else Tone.Warn)
                }
                Text(formatRupees(r.optLong("incentive_paise")), style = MaterialTheme.typography.titleLarge, color = Navy)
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
