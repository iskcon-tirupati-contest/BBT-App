package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Maroon
import com.iskcon.bbt.ui.theme.Saffron
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun ReportsTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var section by remember { mutableStateOf(LiveReportsBridge.initialSection) }
    LaunchedEffect(LiveReportsBridge.navTick) {
        section = LiveReportsBridge.initialSection
    }

    val today = remember { LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE) }
    var from by remember { mutableStateOf(today) }
    var to by remember { mutableStateOf(today) }
    var perfPreset by remember { mutableStateOf("Today") }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Reports", style = MaterialTheme.typography.headlineMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = section == ReportsSection.SalesHistory,
                onClick = { section = ReportsSection.SalesHistory },
                label = { Text("Sales history") }
            )
            FilterChip(
                selected = section == ReportsSection.Performance,
                onClick = { section = ReportsSection.Performance },
                label = { Text("My performance") }
            )
            FilterChip(
                selected = section == ReportsSection.Incentives,
                onClick = { section = ReportsSection.Incentives },
                label = { Text("My incentives") }
            )
        }

        when (section) {
            ReportsSection.SalesHistory -> SalesHistorySection(
                session = session,
                from = from,
                to = to,
                onFrom = { from = it },
                onTo = { to = it },
                onToday = { from = today; to = today },
                run = run,
                submit = submit,
                refreshAll = refreshAll
            )
            ReportsSection.Performance -> PerformanceSection(
                session = session,
                from = from,
                to = to,
                onFrom = { from = it },
                onTo = { to = it },
                preset = perfPreset,
                onPreset = { label, f, t ->
                    perfPreset = label
                    from = f
                    to = t
                },
                today = today,
                run = run
            )
            ReportsSection.Incentives -> IncentivesSection(session = session, run = run)
        }
    }
}

@Composable
private fun SalesHistorySection(
    session: LiveSession,
    from: String,
    to: String,
    onFrom: (String) -> Unit,
    onTo: (String) -> Unit,
    onToday: () -> Unit,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var voidReason by remember { mutableStateOf("") }
    var confirmVoid by remember { mutableStateOf(false) }
    suspend fun reloadSales() {
        session.mySales = rows(
            request(
                queryPath("/sales/mine", mapOf("from" to from, "to" to to, "locationId" to session.stallId.ifBlank { null })),
                session.token
            )
        )
    }
    Text("Sales history", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onToday) { Text("Today") }
    }
    OutlinedTextField(from, onFrom, label = { Text("From (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(to, onTo, label = { Text("To (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Button(
        enabled = !session.busy,
        onClick = {
            run {
                reloadSales()
                session.saleDetail = null
            }
        }
    ) { Text("Load sales") }

    if (session.mySales.isEmpty()) {
        Text("No sales loaded", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    session.mySales.forEach { sale ->
        Column(
            Modifier
                .fillMaxWidth()
                .clickable {
                    run {
                        session.saleDetail = JSONObject(request("/sales/${sale.getString("id")}", session.token))
                        confirmVoid = false
                        voidReason = ""
                    }
                }
                .padding(vertical = 6.dp)
        ) {
            val voided = !sale.isNull("voidedAt")
            Text(
                (if (voided) "VOIDED • " else "") +
                    "${istTime(sale.optString("createdAt"))} • ${formatRupees(sale.optLong("totalPaise"))} • ${sale.optString("paymentMethod").ifBlank { sale.optString("payment_method") }}",
                style = MaterialTheme.typography.titleMedium,
                color = if (voided) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
            Text(
                sale.optString("linesSummary").ifBlank { sale.optString("lines_summary") }
                    .ifBlank { sale.optString("createdAt").ifBlank { sale.optString("created_at") } },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    session.saleDetail?.let { detail ->
        Spacer(Modifier.height(8.dp))
        Text("Sale detail", style = MaterialTheme.typography.titleMedium)
        Text("ID: ${detail.optString("id")}")
        Text("Total: ${formatRupees(detail.optLong("totalPaise"))}")
        Text(
            "Payment: ${detail.optString("paymentMethod").ifBlank { detail.optString("payment_method") }}"
        )
        Text(
            "Time: ${detail.optString("createdAt").ifBlank { detail.optString("created_at") }}"
        )
        val lines = detail.optJSONArray("lines") ?: JSONArray()
        (0 until lines.length()).forEach { i ->
            val line = lines.getJSONObject(i)
            val title = session.bookTitle(line.optString("bookId").ifBlank { line.optString("book_id") })
            Text(
                "$title × ${line.optInt("quantity")} • ${formatRupees(line.optLong("lineTotalPaise").takeIf { it > 0 } ?: line.optLong("total_paise"))}"
            )
        }
        if (!detail.isNull("voidedAt")) {
            Text(
                "Voided ${istTime(detail.optString("voidedAt"))}: ${detail.optString("voidReason")}",
                color = MaterialTheme.colorScheme.error
            )
        } else if (saleShiftOpen(session, detail.optString("shiftId"))) {
            if (!confirmVoid) {
                OutlinedButton(onClick = { confirmVoid = true }) { Text("Void this sale") }
            } else {
                Text(
                    "Books go back into stall stock. Return ${formatRupees(detail.optLong("totalPaise"))} to the customer " +
                        if (detail.optString("paymentMethod") == "upi") "by UPI refund." else "in cash.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    voidReason, { voidReason = it.take(500) },
                    label = { Text("Reason (wrong book, customer cancelled…)") }, modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !session.busy && session.pending.isEmpty() && voidReason.isNotBlank(),
                        onClick = {
                            val saleId = detail.optString("id")
                            val body = JSONObject().put("requestId", newRequestId()).put("saleId", saleId).put("reason", voidReason.trim())
                            run {
                                val r = submit("/sales/void", body)
                                session.message = "Sale voided. Refund ${formatRupees(r.optLong("refundPaise"))} (${r.optString("method")})"
                                confirmVoid = false
                                voidReason = ""
                                session.saleDetail = JSONObject(request("/sales/$saleId", session.token))
                                reloadSales()
                                refreshAll()
                            }
                        }
                    ) { Text("Confirm void") }
                    TextButton(onClick = { confirmVoid = false }) { Text("Cancel") }
                }
            }
        } else {
            Muted("Shift closed: this sale can no longer be voided.")
        }
        TextButton(onClick = { session.saleDetail = null }) { Text("Close detail") }
    }
}

@Composable
private fun PerformanceSection(
    session: LiveSession,
    from: String,
    to: String,
    onFrom: (String) -> Unit,
    onTo: (String) -> Unit,
    preset: String,
    onPreset: (String, String, String) -> Unit,
    today: String,
    run: (suspend () -> Unit) -> Unit
) {
    val todayDate = LocalDate.parse(today)
    Text("My performance", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            "Today" to (today to today),
            "Week" to (todayDate.minusDays(6).toString() to today),
            "Month" to (todayDate.withDayOfMonth(1).toString() to today)
        ).forEach { (label, range) ->
            FilterChip(
                selected = preset == label,
                onClick = { onPreset(label, range.first, range.second) },
                label = { Text(label) }
            )
        }
        FilterChip(
            selected = preset == "Custom",
            onClick = { onPreset("Custom", from, to) },
            label = { Text("Custom") }
        )
    }
    OutlinedTextField(from, onFrom, label = { Text("From (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(to, onTo, label = { Text("To (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Button(enabled = !session.busy, onClick = {
        run {
            session.performance = JSONObject(
                request(
                    queryPath("/reports/seller-performance", mapOf("from" to from, "to" to to)),
                    session.token
                )
            )
        }
    }) { Text("Load performance") }

    val perf = session.performance
    if (perf == null) {
        Text("No performance data loaded", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val totals = perf.optJSONObject("totals") ?: perf
    fun tLong(vararg keys: String): Long {
        for (k in keys) if (totals.has(k)) return totals.optLong(k)
        return 0L
    }
    fun tDouble(vararg keys: String): Double {
        for (k in keys) if (totals.has(k)) return totals.optDouble(k)
        return 0.0
    }

    Text("Personal recorded: ${formatRupees(tLong("personalRecordedPaise", "personal_recorded_paise"))}")
    Text("Transactions: ${totals.optInt("txnCount").takeIf { totals.has("txnCount") } ?: totals.optInt("txn_count")}")
    Text("Books distributed: ${totals.optInt("booksDistributed").takeIf { totals.has("booksDistributed") } ?: totals.optInt("books_distributed")}")
    Text("Assigned shift sales: ${formatRupees(tLong("assignedShiftSalesPaise", "assigned_shift_sales_paise"))}")
    Text("Allocated credit: ${formatRupees(tLong("allocatedCreditPaise", "allocated_credit_paise"))}")
    Text("Rate: ${"%.2f".format(tDouble("ratePercent", "rate_percent"))}%")
    Text("Estimated (open): ${formatRupees(tLong("estimatedIncentivePaise", "estimated_incentive_paise"))}")
    Text("Final (closed): ${formatRupees(tLong("finalIncentivePaise", "final_incentive_paise"))}")
    Text("Approved: ${formatRupees(tLong("approvedIncentivePaise", "approved_incentive_paise"))}")

    val daily = perf.optJSONArray("daily") ?: JSONArray()
    if (daily.length() > 0) {
        Spacer(Modifier.height(8.dp))
        Text("Daily series", style = MaterialTheme.typography.titleMedium)
        val values = (0 until daily.length()).map { i ->
            val d = daily.getJSONObject(i)
            d.optLong("personalRecordedPaise").takeIf { d.has("personalRecordedPaise") }
                ?: d.optLong("personal_recorded_paise")
        }
        val max = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val barWidth = size.width / (values.size * 1.4f)
            values.forEachIndexed { i, v ->
                val h = (v.toFloat() / max.toFloat()) * size.height
                drawRect(
                    color = if (i % 2 == 0) Maroon else Saffron,
                    topLeft = Offset(i * barWidth * 1.4f, size.height - h),
                    size = Size(barWidth, h)
                )
            }
        }
        (0 until daily.length()).forEach { i ->
            val d = daily.getJSONObject(i)
            val date = d.optString("date").ifBlank { d.optString("business_date") }
            val value = d.optLong("personalRecordedPaise").takeIf { d.has("personalRecordedPaise") }
                ?: d.optLong("personal_recorded_paise")
            val txns = d.optInt("txnCount").takeIf { d.has("txnCount") } ?: d.optInt("txn_count")
            Text("$date • ${formatRupees(value)} • $txns txn")
        }
    }
}

@Composable
private fun IncentivesSection(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit
) {
    Text("My incentives", style = MaterialTheme.typography.titleMedium)
    Button(enabled = !session.busy, onClick = {
        run { session.incentives = rows(request("/incentives", session.token)) }
    }) { Text("Load incentives") }
    if (session.incentives.isEmpty()) {
        Text("No incentives loaded", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    session.incentives.forEach { row ->
        val amount = row.optLong("amountPaise").takeIf { row.has("amountPaise") }
            ?: row.optLong("amount_paise").takeIf { row.has("amount_paise") }
            ?: row.optLong("estimatedIncentivePaise").takeIf { row.has("estimatedIncentivePaise") }
            ?: row.optLong("final_incentive_paise")
        Text(
            "${row.optString("business_date").ifBlank { row.optString("businessDate") }} • " +
                "${row.optString("status")} • ${formatRupees(amount)}",
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

/** A sale can be voided only while its shift is still open. */
private fun saleShiftOpen(session: LiveSession, shiftId: String): Boolean {
    if (shiftId.isBlank() || shiftId == "null") return false
    if (session.shifts.any { it.optString("id") == shiftId && it.optString("status") == "open" }) return true
    val d = session.dashboard ?: return false
    return d.optString("shiftId") == shiftId && d.optString("shiftStatus") == "open"
}
