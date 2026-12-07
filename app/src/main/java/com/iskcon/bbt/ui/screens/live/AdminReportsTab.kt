package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

private enum class AdminReport(val label: String) {
    Sales("Sales"), StockValue("Stock value"), LowStock("Low stock"), Cash("Cash differences"), UpiReview("UPI review")
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

/** Signed rupee amount: "+₹50", "−₹20", "₹0". */
private fun signedRupees(paise: Long): String = when {
    paise > 0 -> "+" + formatRupees(paise)
    paise < 0 -> "−" + formatRupees(-paise)
    else -> formatRupees(0L)
}

/** Super admin: sales by day/stall/title, stock value per location, reorder list and shift cash differences. */
@Composable
fun AdminReportsTab(session: LiveSession, run: (suspend () -> Unit) -> Unit) {
    var report by remember { mutableStateOf(AdminReport.Sales) }
    val today = remember { LocalDate.now(ZoneId.of("Asia/Kolkata")) }
    var from by remember { mutableStateOf(today.toString()) }
    var to by remember { mutableStateOf(today.toString()) }
    var locationId by remember { mutableStateOf("") }
    var threshold by remember { mutableStateOf("3") }
    var onlyMismatch by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<JSONObject?>(null) }

    val stalls = session.directory.ifEmpty { session.locations }.filter { it.optString("kind") == "stall" }
    val stallFilter = listOf(JSONObject().put("id", "").put("name", "All stalls")) + stalls

    fun load() = run {
        val loc = locationId.ifBlank { null }
        val path = when (report) {
            AdminReport.Sales -> queryPath("/reports/sales-summary", mapOf("from" to from, "to" to to, "locationId" to loc))
            AdminReport.StockValue -> "/reports/stock-value"
            AdminReport.LowStock -> queryPath("/reports/low-stock", mapOf("locationId" to loc, "threshold" to threshold.trim()))
            AdminReport.UpiReview -> "/payments/razorpay/review"
            AdminReport.Cash -> queryPath(
                "/reports/cash-differences",
                mapOf("from" to from, "to" to to, "locationId" to loc, "onlyMismatch" to onlyMismatch.toString())
            )
        }
        result = if (report == AdminReport.UpiReview) JSONObject().put("rows", JSONArray(request(path, session.token)))
        else JSONObject(request(path, session.token))
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Reports", style = MaterialTheme.typography.headlineMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AdminReport.values().forEach { r ->
                FilterChip(selected = report == r, onClick = { report = r; result = null }, label = { Text(r.label) })
            }
        }

        if (report == AdminReport.Sales || report == AdminReport.Cash) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { from = today.toString(); to = today.toString() }) { Text("Today") }
                OutlinedButton(onClick = { from = today.minusDays(6).toString(); to = today.toString() }) { Text("7 days") }
                OutlinedButton(onClick = { from = today.withDayOfMonth(1).toString(); to = today.toString() }) { Text("This month") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(from, { from = it }, label = { Text("From") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(to, { to = it }, label = { Text("To") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Muted("Up to 92 days. Dates are IST.")
        }
        if (report == AdminReport.UpiReview) Muted("UPI payments that reached Razorpay but couldn't become a sale. Refund in the Razorpay dashboard, or record the sale another way.")
        if (report != AdminReport.StockValue && report != AdminReport.UpiReview) LocationChips(stallFilter, locationId) { locationId = it }
        if (report == AdminReport.LowStock) {
            OutlinedTextField(
                threshold, { v -> threshold = v.filter { it.isDigit() }.take(4) },
                label = { Text("Show titles with stall qty at or below") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Muted("Titles sold in the last 30 days, with what the godown can send.")
        }
        if (report == AdminReport.Cash) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(onlyMismatch, { onlyMismatch = it })
                Text("Only shifts with a difference")
            }
        }
        Button(enabled = !session.busy, onClick = { load() }) { Text("Load") }

        result?.let { r ->
            when (report) {
                AdminReport.Sales -> SalesSummary(r)
                AdminReport.StockValue -> StockValue(r)
                AdminReport.LowStock -> LowStock(r)
                AdminReport.Cash -> CashDifferences(r)
                AdminReport.UpiReview -> UpiReview(r)
            }
        }
    }
}

@Composable
private fun SalesSummary(r: JSONObject) {
    val t = r.optJSONObject("totals") ?: JSONObject()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(formatRupees(t.optLong("total_paise")), style = MaterialTheme.typography.headlineSmall)
            Text("Cash ${formatRupees(t.optLong("cash_paise"))} • UPI ${formatRupees(t.optLong("upi_paise"))}")
            Text("${t.optInt("books")} books • ${t.optInt("txns")} sales • ${t.optInt("voided")} voided")
            if (t.optLong("discount_paise") > 0) Text("Discounts given ${formatRupees(t.optLong("discount_paise"))} on ${t.optInt("discounted")} sales", color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (t.optLong("refund_paise") > 0) Text(
                "Returns −${formatRupees(t.optLong("refund_paise"))} (${t.optInt("books_returned")} books) • Net ${formatRupees(t.optLong("net_paise"))}",
                color = MaterialTheme.colorScheme.error
            )
        }
    }
    SectionTitle("By day and stall")
    val days = r.optJSONArray("byDay").objects()
    if (days.isEmpty()) Muted("No sales in this period")
    days.forEach { d ->
        Column {
            Text("${d.optString("day")} • ${d.optString("location_name")} • ${formatRupees(d.optLong("total_paise"))}", style = MaterialTheme.typography.bodyMedium)
            Muted(
                "${d.optInt("books")} books, ${d.optInt("txns")} sales • cash ${formatRupees(d.optLong("cash_paise"))}, UPI ${formatRupees(d.optLong("upi_paise"))}" +
                    (if (d.optInt("voided") > 0) " • ${d.optInt("voided")} voided" else "") +
                    (if (d.optLong("refund_paise") > 0) " • returns −${formatRupees(d.optLong("refund_paise"))}" else "") +
                    (if (d.optLong("discount_paise") > 0) " • discount ${formatRupees(d.optLong("discount_paise"))}" else "")
            )
        }
    }
    SectionTitle("Top titles")
    r.optJSONArray("byTitle").objects().forEachIndexed { i, b ->
        Text("${i + 1}. ${b.optString("title")} (${b.optString("language")}) • ${b.optInt("books")} • ${formatRupees(b.optLong("total_paise"))}", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun StockValue(r: JSONObject) {
    val total = r.optJSONObject("total") ?: JSONObject()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(formatRupees(total.optLong("value_paise")), style = MaterialTheme.typography.headlineSmall)
            Text("%,d units across all locations".format(total.optLong("units")))
            Muted("Valued at today's standard price.")
        }
    }
    r.optJSONArray("locations").objects().forEach { l ->
        Column {
            Text("${l.optString("name")} (${l.optString("kind")}) • ${formatRupees(l.optLong("value_paise"))}", style = MaterialTheme.typography.bodyMedium)
            Muted(
                "%,d units • %d titles".format(l.optLong("units"), l.optInt("titles")) +
                    if (l.optLong("unpriced_units") > 0) " • %,d units without price".format(l.optLong("unpriced_units")) else ""
            )
        }
    }
}

@Composable
private fun LowStock(r: JSONObject) {
    val rows = r.optJSONArray("rows").objects()
    SectionTitle("${rows.size} titles to restock")
    if (rows.isEmpty()) Muted("Nothing at or below ${r.optInt("threshold")}")
    rows.groupBy { it.optString("location_name") }.forEach { (stall, items) ->
        SectionTitle(stall)
        items.forEach { x ->
            Column {
                Text("${x.optString("title")} (${x.optString("language")})", style = MaterialTheme.typography.bodyMedium)
                Muted(
                    "At stall ${x.optInt("stall_qty")} • sold ${x.optInt("sold_30d")} in 30 days • godown ${x.optInt("godown_qty")}" +
                        if (x.optInt("godown_qty") == 0) " (none to send)" else ""
                )
            }
        }
    }
}

@Composable
private fun CashDifferences(r: JSONObject) {
    val net = r.optJSONObject("net") ?: JSONObject()
    val rows = r.optJSONArray("rows").objects()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Net cash ${signedRupees(net.optLong("cash_diff_paise"))}", style = MaterialTheme.typography.titleLarge)
            Text("Net UPI ${signedRupees(net.optLong("upi_diff_paise"))}")
            Muted("${rows.size} closed shifts. + means more than expected, − means short.")
        }
    }
    rows.forEach { s ->
        Column {
            Text(
                "${s.optString("business_date")} • ${s.optString("location_name")} • cash ${signedRupees(s.optLong("cash_diff_paise"))}, UPI ${signedRupees(s.optLong("upi_diff_paise"))}",
                style = MaterialTheme.typography.bodyMedium
            )
            Muted(
                "Cash expected ${formatRupees(s.optLong("expected_cash_paise"))}, counted ${formatRupees(s.optLong("counted_cash_paise"))} • " +
                    "closed by ${s.optString("closed_by")}" + (if (s.optBoolean("approved")) " • approved" else " • not approved") +
                    s.optString("notes").takeIf { it.isNotBlank() && it != "null" }?.let { " • $it" }.orEmpty()
            )
        }
    }
}

@Composable
private fun UpiReview(r: JSONObject) {
    val rows = r.optJSONArray("rows").objects()
    SectionTitle("${rows.size} payments need review")
    if (rows.isEmpty()) Muted("Nothing to review")
    rows.forEach { o ->
        Column {
            Text("${istTime(o.optString("createdAt"))} • ${o.optString("locationName")} • paid ${formatRupees(o.optLong("paidAmountPaise"))}", style = MaterialTheme.typography.bodyMedium)
            Muted("Cart ${formatRupees(o.optLong("amountPaise"))} • seller ${o.optString("seller")} • ${o.optString("paymentId")} • ${o.optString("reviewReason")}")
        }
    }
}
