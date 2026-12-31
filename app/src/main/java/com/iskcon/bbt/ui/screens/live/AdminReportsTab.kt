package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

private enum class AdminReport(val label: String, val icon: ImageVector) {
    Sales("Sales", Icons.Filled.Assessment),
    Stalls("By stall", Icons.Filled.Storefront),
    Staff("By staff", Icons.Filled.Groups),
    Books("By book", Icons.AutoMirrored.Filled.MenuBook),
    Bills("Bills", Icons.AutoMirrored.Filled.ReceiptLong),
    StockValue("Stock value", Icons.Filled.Inventory),
    LowStock("Low stock", Icons.Filled.TrendingDown),
    Cash("Cash", Icons.Filled.AccountBalanceWallet),
    UpiReview("UPI review", Icons.Filled.QrCode2),
    Errors("App errors", Icons.Filled.BugReport)
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

/** Signed rupee amount: "+₹50", "−₹20", "₹0". */
private fun signedRupees(paise: Long): String = when {
    paise > 0 -> "+" + formatRupees(paise)
    paise < 0 -> "−" + formatRupees(-paise)
    else -> formatRupees(0L)
}

/**
 * Super admin reports. Each report loads by itself when its filters change (no Load button);
 * results are cached for this visit, so switching back and forth is instant.
 */
@Composable
fun AdminReportsTab(session: LiveSession, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, refreshAll: suspend () -> Unit) {
    var report by rememberSaveable { mutableStateOf(AdminReport.Sales) }
    val today = remember { todayIst().toString() }
    var from by rememberSaveable { mutableStateOf(today) }
    var to by rememberSaveable { mutableStateOf(today) }
    var locationId by rememberSaveable { mutableStateOf("") }
    var threshold by rememberSaveable { mutableStateOf("3") }
    var onlyMismatch by rememberSaveable { mutableStateOf(true) }
    var errorDays by rememberSaveable { mutableIntStateOf(7) }
    var bill by rememberSaveable { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val cache = remember { mutableStateMapOf<String, JSONObject>() }

    val stalls = session.directory.ifEmpty { session.locations }.filter { it.optString("kind") == "stall" }
    val stallFilter = listOf(JSONObject().put("id", "").put("name", "All stalls")) + stalls

    val loc = locationId.ifBlank { null }
    val path = when (report) {
        AdminReport.Sales -> queryPath("/reports/sales-summary", mapOf("from" to from, "to" to to, "locationId" to loc))
        AdminReport.Stalls -> queryPath("/reports/stall-days", mapOf("from" to from, "to" to to, "locationId" to loc))
        AdminReport.Staff -> queryPath("/reports/staff", mapOf("from" to from, "to" to to))
        AdminReport.Books -> queryPath("/reports/books", mapOf("from" to from, "to" to to, "locationId" to loc))
        AdminReport.Bills -> "/sales?limit=100"
        AdminReport.StockValue -> "/reports/stock-value"
        AdminReport.LowStock -> queryPath("/reports/low-stock", mapOf("locationId" to loc, "threshold" to threshold.ifBlank { "0" }))
        AdminReport.UpiReview -> "/payments/razorpay/review"
        AdminReport.Errors -> queryPath("/client-errors", mapOf("days" to errorDays.toString()))
        AdminReport.Cash -> queryPath("/reports/cash-differences", mapOf("from" to from, "to" to to, "locationId" to loc, "onlyMismatch" to onlyMismatch.toString()))
    }
    LaunchedEffect(path, reload) {
        error = ""
        if (reload == 0 && cache.containsKey(path)) return@LaunchedEffect
        if (report == AdminReport.LowStock) delay(350) // let the threshold settle while typing
        loading = true
        runCatching {
            val raw = request(path, session.token)
            if (report == AdminReport.UpiReview || report == AdminReport.Bills) JSONObject().put("rows", JSONArray(raw)) else JSONObject(raw)
        }.onSuccess { cache[path] = it }.onFailure { error = it.message ?: "Could not load report" }
        loading = false
    }
    val result = cache[path]

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Report picker: icon tiles
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AdminReport.values().forEach { r -> ReportTile(r, report == r) { report = r } }
        }

        RoyalCard {
            when (report) {
                AdminReport.Sales, AdminReport.Cash, AdminReport.Stalls, AdminReport.Staff, AdminReport.Books -> RoyalDateRange(from, to, { f, t -> from = f; to = t }, maxDays = 92)
                AdminReport.Bills -> Muted("Find any bill to take books back from a customer, or to void it while its shift is open.")
                AdminReport.StockValue -> Muted("Units at every location, valued at today's standard price.")
                AdminReport.Errors -> {
                    Muted("Crashes and unexpected errors sent by phones (same bug grouped). Tap one to see the technical details.")
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1 to "Today", 7 to "7 days", 30 to "30 days").forEach { (d, l) -> AdminChip(l, errorDays == d) { errorDays = d } }
                    }
                }
                AdminReport.UpiReview -> Muted("UPI payments that reached Razorpay but couldn't become a sale. Refund in the Razorpay dashboard, or record the sale another way.")
                AdminReport.LowStock -> {
                    RoyalField(threshold, { v -> threshold = v.filter { it.isDigit() }.take(4) }, "Show titles with stall qty at or below", keyboard = KeyboardType.Number)
                    Spacer(Modifier.height(4.dp))
                    Muted("Titles sold in the last 30 days, with what the godown can send.")
                }
            }
            if (report != AdminReport.Bills && report != AdminReport.StockValue && report != AdminReport.Staff && report != AdminReport.UpiReview && report != AdminReport.Errors) {
                Spacer(Modifier.height(10.dp))
                LocationChips(stallFilter, locationId) { locationId = it }
            }
            if (report == AdminReport.Cash) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(onlyMismatch, { onlyMismatch = it })
                Text("Only shifts with a difference", color = Navy)
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(report.label, color = Navy, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (loading) Text("Loading…", color = Muted2, style = MaterialTheme.typography.labelMedium)
            IconButton(enabled = !loading, onClick = { reload++ }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = Navy) }
        }
        if (error.isNotEmpty()) Text(error, color = Danger)
        if (result == null && error.isEmpty()) repeat(3) { Box(Modifier.fillMaxWidth().height(80.dp).clip(RoundedCornerShape(18.dp)).shimmer()) }
        if (result != null) AnimatedContent(report to result, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(120)) }, label = "report") { (rep, r) ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (rep) {
                    AdminReport.Sales -> SalesSummary(r)
                    AdminReport.Stalls -> StallDaysReport(session, r)
                    AdminReport.Staff -> StaffListReport(session, r, from, to)
                    AdminReport.Books -> BooksReport(r, stallFilter.firstOrNull { it.optString("id") == locationId }?.optString("name").orEmpty())
                    AdminReport.Bills -> BillsReport(session, r.optJSONArray("rows").objects(), bill, { bill = it; if (it == null) reload++ }, run, submit, refreshAll)
                    AdminReport.StockValue -> StockValue(r)
                    AdminReport.LowStock -> LowStock(r)
                    AdminReport.Cash -> CashDifferences(r)
                    AdminReport.UpiReview -> UpiReview(r)
                    AdminReport.Errors -> AppErrors(r)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ReportTile(r: AdminReport, selected: Boolean, onClick: () -> Unit) {
    Surface(
        Modifier.width(92.dp).bouncyClick(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) Navy else Color.White,
        shadowElevation = if (selected) 6.dp else 1.dp
    ) {
        Column(Modifier.padding(vertical = 12.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(
                    if (selected) Brush.verticalGradient(listOf(Color(0xFFFFD976), Gold)) else Brush.verticalGradient(listOf(Color(0xFFFFF4DC), Color(0xFFFFE6B3)))
                ),
                contentAlignment = Alignment.Center
            ) { Icon(r.icon, contentDescription = null, tint = if (selected) Navy else Saffron, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.height(6.dp))
            Text(r.label, color = if (selected) Color.White else Navy, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** Row with a proportional gold bar behind the figures. */
@Composable
internal fun BarRow(title: String, sub: String, value: String, fraction: Float, valueColor: Color = Navy, onClick: (() -> Unit)? = null) {
    RoyalCard(padding = 12, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 2)
            }
            Text(value, color = valueColor, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)).background(Color(0xFFF3E9D2))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Saffron, Gold))))
        }
    }
}

@Composable
private fun SalesSummary(r: JSONObject) {
    val t = r.optJSONObject("totals") ?: JSONObject()
    RoyalHero(
        "Total sales", formatRupees(t.optLong("total_paise")),
        sub = "${t.optInt("books")} books • ${t.optInt("txns")} sales" + (if (t.optInt("voided") > 0) " • ${t.optInt("voided")} voided" else ""),
        figures = listOf("Cash" to formatRupees(t.optLong("cash_paise")), "UPI" to formatRupees(t.optLong("upi_paise")), "Net" to formatRupees(t.optLong("net_paise", t.optLong("total_paise"))))
    )
    if (t.optLong("offline_paise") > 0) RoyalCard {
        KeyValue("UPI Online (Razorpay)", formatRupees(t.optLong("upi_paise") - t.optLong("offline_paise")))
        KeyValue("UPI Offline (stall QR, check in its app)", formatRupees(t.optLong("offline_paise")))
    }
    if (listOf("discount_paise", "refund_paise", "donation_paise", "offer_value_paise").any { t.optLong(it) > 0 }) RoyalCard {
        if (t.optLong("donation_paise") > 0) KeyValue("Donations (extra from maximum price)", formatRupees(t.optLong("donation_paise")))
        if (t.optLong("offer_value_paise") > 0) KeyValue("Free offer items given", formatRupees(t.optLong("offer_value_paise")))
        if (t.optLong("discount_paise") > 0) KeyValue("Discounts on ${t.optInt("discounted")} sales", formatRupees(t.optLong("discount_paise")))
        if (t.optLong("refund_paise") > 0) KeyValue("Returns (${t.optInt("books_returned")} books)", "−" + formatRupees(t.optLong("refund_paise")), Danger)
    }
    SectionTitle("By day and stall")
    val days = r.optJSONArray("byDay").objects()
    if (days.isEmpty()) RoyalEmpty(Icons.Filled.Assessment, "No sales in this period")
    val maxDay = days.maxOfOrNull { it.optLong("total_paise") }?.coerceAtLeast(1) ?: 1
    days.forEach { d ->
        BarRow(
            "${prettyDate(d.optString("day"))} • ${d.optString("location_name")}",
            "${d.optInt("books")} books, ${d.optInt("txns")} sales • cash ${formatRupees(d.optLong("cash_paise"))}, UPI ${formatRupees(d.optLong("upi_paise"))}" +
                (if (d.optInt("voided") > 0) " • ${d.optInt("voided")} voided" else "") +
                (if (d.optLong("refund_paise") > 0) " • returns −${formatRupees(d.optLong("refund_paise"))}" else "") +
                (if (d.optLong("discount_paise") > 0) " • discount ${formatRupees(d.optLong("discount_paise"))}" else ""),
            formatRupees(d.optLong("total_paise")), d.optLong("total_paise").toFloat() / maxDay
        )
    }
    val titles = r.optJSONArray("byTitle").objects()
    if (titles.isNotEmpty()) {
        SectionTitle("Top titles")
        val maxT = titles.maxOfOrNull { it.optLong("total_paise") }?.coerceAtLeast(1) ?: 1
        titles.forEachIndexed { i, b ->
            BarRow("${i + 1}. ${b.optString("title")}", "${b.optString("language")} • ${b.optInt("books")} books", formatRupees(b.optLong("total_paise")), b.optLong("total_paise").toFloat() / maxT)
        }
    }
}

@Composable
private fun StockValue(r: JSONObject) {
    val total = r.optJSONObject("total") ?: JSONObject()
    RoyalHero("Stock value", formatRupees(total.optLong("value_paise")), sub = "%,d units across all locations".format(total.optLong("units")))
    SectionTitle("By location")
    val locs = r.optJSONArray("locations").objects()
    val max = locs.maxOfOrNull { it.optLong("value_paise") }?.coerceAtLeast(1) ?: 1
    locs.forEach { l ->
        BarRow(
            l.optString("name"),
            "${l.optString("kind").replaceFirstChar { it.uppercase() }} • %,d units • %d titles".format(l.optLong("units"), l.optInt("titles")) +
                if (l.optLong("unpriced_units") > 0) " • %,d without price".format(l.optLong("unpriced_units")) else "",
            formatRupees(l.optLong("value_paise")), l.optLong("value_paise").toFloat() / max
        )
    }
}

@Composable
private fun LowStock(r: JSONObject) {
    val rows = r.optJSONArray("rows").objects()
    RoyalHero("Titles to restock", rows.size.toString(), sub = "Stall qty at or below ${r.optInt("threshold")}")
    if (rows.isEmpty()) RoyalEmpty(Icons.Filled.Inventory, "Nothing at or below ${r.optInt("threshold")}")
    rows.groupBy { it.optString("location_name") }.forEach { (stall, items) ->
        SectionTitle(stall)
        items.forEach { x ->
            RoyalCard(padding = 12) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(x.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${x.optString("language")} • sold ${x.optInt("sold_30d")} in 30 days", color = Muted2, style = MaterialTheme.typography.labelSmall)
                    }
                    RoyalTag("Stall ${x.optInt("stall_qty")}", Danger)
                    Spacer(Modifier.width(6.dp))
                    RoyalTag(if (x.optInt("godown_qty") == 0) "Godown 0" else "Godown ${x.optInt("godown_qty")}", if (x.optInt("godown_qty") == 0) Muted2 else Success)
                }
            }
        }
    }
}

@Composable
private fun CashDifferences(r: JSONObject) {
    val net = r.optJSONObject("net") ?: JSONObject()
    val rows = r.optJSONArray("rows").objects()
    RoyalHero(
        "Net cash difference", signedRupees(net.optLong("cash_diff_paise")),
        sub = "${rows.size} closed shifts • + more than expected, − short",
        figures = listOf("UPI difference" to signedRupees(net.optLong("upi_diff_paise")), "Shifts" to rows.size.toString())
    )
    if (rows.isEmpty()) RoyalEmpty(Icons.Filled.AccountBalanceWallet, "No differences in this period")
    rows.forEach { s ->
        val cash = s.optLong("cash_diff_paise")
        RoyalCard(padding = 12) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${prettyDate(s.optString("business_date"))} • ${s.optString("location_name")}", color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Closed by ${s.optString("closed_by").takeIf { it.isNotBlank() && it != "null" } ?: "auto (23:59)"}", color = Muted2, style = MaterialTheme.typography.labelSmall)
                }
                Text(signedRupees(cash), color = if (cash < 0) Danger else if (cash > 0) Success else Navy, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(6.dp))
            KeyValue("Cash expected / counted", "${formatRupees(s.optLong("expected_cash_paise"))} / ${formatRupees(s.optLong("counted_cash_paise"))}")
            KeyValue("UPI difference", signedRupees(s.optLong("upi_diff_paise")))
            s.optString("notes").takeIf { it.isNotBlank() && it != "null" }?.let { Muted(it) }
        }
    }
}

@Composable
private fun UpiReview(r: JSONObject) {
    val rows = r.optJSONArray("rows").objects()
    RoyalHero("Payments to review", rows.size.toString(), sub = "Paid on Razorpay, not recorded as a sale")
    if (rows.isEmpty()) RoyalEmpty(Icons.Filled.QrCode2, "Nothing to review")
    rows.forEach { o ->
        RoyalCard(padding = 12) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${o.optString("locationName")} • ${istTime(o.optString("createdAt"))}", color = Navy, fontWeight = FontWeight.SemiBold)
                    Text("Seller ${o.optString("seller")} • ${o.optString("reviewReason")}", color = Muted2, style = MaterialTheme.typography.labelSmall)
                }
                Text(formatRupees(o.optLong("paidAmountPaise")), color = Navy, fontWeight = FontWeight.Bold)
            }
            KeyValue("Cart", formatRupees(o.optLong("amountPaise")))
            KeyValue("Payment id", o.optString("paymentId"))
        }
    }
}

@Composable
private fun AppErrors(r: JSONObject) {
    val groups = r.optJSONArray("groups").objects()
    RoyalHero(
        "App problems", "${r.optInt("total")} reports",
        sub = "${groups.size} different bugs in the last ${r.optInt("days")} day(s)",
        figures = listOf("Crashes" to r.optInt("crashes").toString(), "Other errors" to (r.optInt("total") - r.optInt("crashes")).toString())
    )
    if (groups.isEmpty()) RoyalEmpty(Icons.Filled.BugReport, "No crashes or errors reported")
    groups.forEach { g -> ErrorGroup(g) }
}

@Composable
private fun ErrorGroup(g: JSONObject) {
    var open by remember { mutableStateOf(false) }
    val crash = g.optString("kind") == "crash"
    fun list(k: String) = g.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    RoyalCard(onClick = { open = !open }, padding = 12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoyalTag(if (crash) "Crash" else "Error", if (crash) Danger else Saffron, solid = crash)
            Spacer(Modifier.width(8.dp))
            Text(g.optString("screen").takeIf { it.isNotBlank() && it != "null" } ?: "unknown screen", color = Muted2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text("×${g.optInt("count")}", color = Navy, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Text(g.optString("message"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = if (open) 6 else 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(4.dp))
        Text(
            "${g.optInt("people")} people • last ${istTime(g.optString("last_seen"))}" +
                (g.optString("last_user").takeIf { it.isNotBlank() && it != "null" }?.let { " ($it)" } ?: "") +
                " • versions " + list("versions").joinToString(", ").ifBlank { "?" },
            color = Muted2, style = MaterialTheme.typography.labelSmall
        )
        if (open) {
            Spacer(Modifier.height(6.dp))
            Text("Phones: " + list("devices").joinToString(", ").ifBlank { "?" }, color = Muted2, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(6.dp))
            Surface(color = Color(0xFFF6F2E8), shape = RoundedCornerShape(10.dp)) {
                Text(
                    g.optString("stack").takeIf { it != "null" }.orEmpty().lines().take(25).joinToString("\n"),
                    color = Navy, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(8.dp)
                )
            }
        }
    }
}
