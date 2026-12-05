package com.iskcon.bbt.ui.screens.live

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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONObject

@Composable
fun HomeTab(
    session: LiveSession,
    onSelectStall: (String) -> Unit,
    onRefresh: () -> Unit,
    onGoSell: () -> Unit,
    onGoReports: (ReportsSection) -> Unit,
    onGoStock: () -> Unit,
    onGoProfile: () -> Unit
) {
    val dash = session.dashboard
    val estimate = session.incentiveEstimate
    val shift = session.openShift
    val reason = session.shiftUnavailableReason

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            session.displayName.ifBlank { session.username }.ifBlank { "Seller" },
            style = MaterialTheme.typography.headlineMedium
        )
        Text(
            "Role: ${session.role}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text("Assigned stall", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            session.stallLocations.forEach { loc ->
                val id = loc.optString("id")
                FilterChip(
                    selected = session.stallId == id,
                    onClick = { onSelectStall(id) },
                    label = { Text(loc.optString("name")) }
                )
            }
        }
        if (session.stallLocations.isEmpty()) {
            Text("No stalls available", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        ShiftStatusBanner(shift = shift, reason = reason, assigned = session.assignedToShift)

        MetricGrid(
            listOf(
                "Today's stall sales" to formatRupees(dashLong(dash, "todayStallSalesPaise", "today_stall_sales_paise")),
                "Books distributed" to dashInt(dash, "todayBooksDistributed", "today_books_distributed").toString(),
                "My sales today" to formatRupees(dashLong(dash, "personalSalesTodayPaise", "personal_sales_today_paise")),
                "Allocated credit" to formatRupees(
                    estimateLong(estimate, "allocatedSalesCreditPaise", "allocated_sales_credit_paise")
                        .takeIf { session.canRecordSale }
                        ?: dashLong(dash, "allocatedSalesCreditPaise", "allocated_sales_credit_paise")
                ),
                "Incentive" to formatRupees(
                    estimateLong(estimate, "estimatedIncentivePaise", "estimated_incentive_paise")
                        .takeIf { it > 0 || session.canRecordSale }
                        ?: dashLong(dash, "estimatedIncentivePaise", "finalIncentivePaise", "estimated_incentive_paise", "final_incentive_paise")
                ),
                "Available stock SKUs" to session.stallStock.count { it.optInt("quantity") > 0 }.toString()
            )
        )

        Button(
            onClick = onGoSell,
            enabled = session.canRecordSale,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Record New Sale") }
        if (!session.canRecordSale && reason != null) {
            Text(
                "Sales disabled: $reason",
                color = Danger,
                style = MaterialTheme.typography.bodyMedium
            )
            TextButton(onClick = onGoSell) { Text("Open Sell tab anyway") }
        }

        Text("Quick links", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onGoReports(ReportsSection.SalesHistory) }) { Text("Sales history") }
            OutlinedButton(onClick = { onGoReports(ReportsSection.Performance) }) { Text("My performance") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onGoStock) { Text("Receive stock") }
            OutlinedButton(onClick = { onGoReports(ReportsSection.Incentives) }) { Text("My incentives") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onGoProfile) { Text("My shift") }
            TextButton(onClick = onRefresh) { Text("Refresh") }
        }
    }
}

@Composable
fun ShiftStatusBanner(shift: JSONObject?, reason: String?, assigned: Boolean) {
    val open = shift != null
    val bg = when {
        open && assigned && reason == null -> Success.copy(alpha = 0.12f)
        else -> Danger.copy(alpha = 0.12f)
    }
    val fg = when {
        open && assigned && reason == null -> Success
        else -> Danger
    }
    val title = when {
        reason != null -> reason
        open && assigned -> "Active shift • ${shift?.optString("business_date").orEmpty()}"
        else -> "Shift unavailable"
    }
    Surface(
        color = bg,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(title, color = fg, style = MaterialTheme.typography.titleMedium)
            if (open) {
                Text(
                    "Shift ID: ${shift?.optString("id").orEmpty()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MetricGrid(items: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) ->
                    Card(
                        modifier = Modifier.weight(1f),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            Text(value, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private fun dashLong(dash: JSONObject?, vararg keys: String): Long {
    if (dash == null) return 0L
    for (k in keys) if (dash.has(k)) return dash.optLong(k)
    return 0L
}

private fun dashInt(dash: JSONObject?, vararg keys: String): Int {
    if (dash == null) return 0
    for (k in keys) if (dash.has(k)) return dash.optInt(k)
    return 0
}

private fun estimateLong(est: JSONObject?, vararg keys: String): Long = dashLong(est, *keys)
