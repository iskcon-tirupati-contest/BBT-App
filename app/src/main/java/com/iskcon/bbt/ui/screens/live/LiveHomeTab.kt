package com.iskcon.bbt.ui.screens.live

import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Seller "Me": stall choice, shift status, today's numbers, incentive, shortcuts and logout. */
@Composable
fun MeTab(
    session: LiveSession,
    onSelectStall: (String) -> Unit,
    onRefresh: () -> Unit,
    onGoReports: (ReportsSection) -> Unit,
    onLogout: () -> Unit
) {
    val dash = session.dashboard
    val estimate = session.incentiveEstimate

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(session.displayName.ifBlank { session.username }, style = MaterialTheme.typography.headlineMedium)
                Muted(
                    listOf(roleLabel(session.role), session.employeeCode.takeIf { it.isNotBlank() }?.let { "Code $it" })
                        .filterNotNull().joinToString(" • ")
                )
            }
        }

        SectionTitle("My stall")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            session.stallLocations.forEach { loc ->
                val id = loc.optString("id")
                FilterChip(selected = session.stallId == id, onClick = { onSelectStall(id) }, label = { Text(loc.optString("name")) })
            }
        }
        if (session.stallLocations.isEmpty()) Muted("No stalls assigned. Ask the admin.")

        ShiftBanner(session)

        OrnamentTitle("Today")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconMetricCard("Stall sales", formatRupees(dashLong(dash, "todayStallSalesPaise")), Icons.Filled.BarChart, gold = true, modifier = Modifier.weight(1f))
            IconMetricCard("Books", dashInt(dash, "todayBooksDistributed").toString(), Icons.AutoMirrored.Filled.MenuBook, gold = false, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconMetricCard("My sales", formatRupees(dashLong(dash, "personalSalesTodayPaise")), Icons.Filled.ShoppingBag, gold = false, modifier = Modifier.weight(1f))
            IconMetricCard(
                "Incentive",
                formatRupees(
                    dashLong(estimate, "estimatedIncentivePaise").takeIf { it > 0 }
                        ?: dashLong(dash, "estimatedIncentivePaise", "finalIncentivePaise")
                ),
                Icons.Filled.CardGiftcard, gold = true, modifier = Modifier.weight(1f)
            )
        }
        Muted("Incentive is an estimate until the shift is closed and approved.")

        SectionTitle("Shortcuts")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onGoReports(ReportsSection.SalesHistory) }) { Text("My sales") }
            OutlinedButton(onClick = { onGoReports(ReportsSection.Performance) }) { Text("Performance") }
            OutlinedButton(onClick = { onGoReports(ReportsSection.Incentives) }) { Text("Incentives") }
        }

        Spacer(Modifier.padding(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = !session.busy, onClick = onRefresh) { Text("Refresh") }
            OutlinedButton(enabled = !session.busy, onClick = onLogout) { Text("Logout", fontWeight = FontWeight.Medium) }
        }
    }
}

fun roleLabel(role: String): String = when (role) {
    "seller" -> "Seller"
    "stall_manager" -> "Stall manager"
    "godown_manager" -> "Godown keeper"
    "super_admin" -> "Admin"
    "auditor" -> "Auditor"
    else -> role
}

private fun dashLong(dash: JSONObject?, vararg keys: String): Long {
    if (dash == null) return 0L
    for (k in keys) if (dash.has(k) && dash.optLong(k) != 0L) return dash.optLong(k)
    return 0L
}

private fun dashInt(dash: JSONObject?, vararg keys: String): Int {
    if (dash == null) return 0
    for (k in keys) if (dash.has(k)) return dash.optInt(k)
    return 0
}
