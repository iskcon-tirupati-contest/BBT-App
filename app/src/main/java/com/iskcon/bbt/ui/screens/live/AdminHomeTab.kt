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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun AdminHomeTab(
    session: LiveSession,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
    onOpenStalls: () -> Unit,
    onOpenStaff: () -> Unit,
    onOpenShifts: () -> Unit,
    onOpenBooks: () -> Unit
) {
    val overview = session.overview
    val locations = overview?.optJSONObject("locations")
    val stockUnits = overview?.optJSONObject("stockUnits")
    val staffByRole = overview?.optJSONObject("staffByRole")
    val shiftsByStatus = overview?.optJSONObject("shiftsByStatus")
    val books = overview?.optJSONObject("books")
    val stalls = overview?.optJSONArray("stalls").toObjectList()

    val godownCount = locations?.optInt("godown") ?: 0
    val stallCount = locations?.optInt("stall") ?: 0
    val godownStock = stockUnits?.optLong("godown") ?: 0L
    val stallStock = stockUnits?.optLong("stall") ?: 0L
    val staffTotal = staffByRole?.keys()?.asSequence()?.sumOf { staffByRole.optInt(it) } ?: 0
    val openShifts = shiftsByStatus?.optInt("open") ?: 0
    val scheduledShifts = shiftsByStatus?.optInt("scheduled") ?: 0
    val booksTotal = books?.optInt("total") ?: 0
    val booksUnpriced = books?.optInt("unpriced") ?: 0

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("BBT Tirupati", style = MaterialTheme.typography.headlineMedium)
                Text(
                    session.displayName.ifBlank { session.username }.ifBlank { "Super Admin" },
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    "Super Admin overview",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(enabled = !session.busy, onClick = onLogout) { Text("Logout") }
        }

        AdminMetricGrid(
            listOf(
                "Godown / Stalls" to "$godownCount / $stallCount",
                "Stock units" to "G $godownStock · S $stallStock",
                "Active staff" to staffTotal.toString(),
                "Shifts" to "Open $openShifts · Sched $scheduledShifts",
                "Books" to "$booksTotal",
                "Unpriced books" to booksUnpriced.toString()
            )
        )

        Text("Stalls", style = MaterialTheme.typography.titleMedium)
        if (stalls.isEmpty()) {
            Text("No stalls yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            stalls.forEach { stall ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(stall.optString("name"), style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Stock qty ${stall.optInt("qty")} · Staff ${stall.optInt("staff_count")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Text("Quick links", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenStalls) { Text("Stalls") }
            OutlinedButton(onClick = onOpenStaff) { Text("Staff") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenShifts) { Text("Shifts") }
            OutlinedButton(onClick = onOpenBooks) { Text("Books") }
        }
        TextButton(onClick = onRefresh) { Text("Refresh") }
    }
}

@Composable
fun AdminProfileTab(
    session: LiveSession,
    onRefresh: () -> Unit,
    onLogout: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Profile", style = MaterialTheme.typography.headlineMedium)
        Text("Name: ${session.displayName.ifBlank { "—" }}")
        Text("Username: ${session.username.ifBlank { "—" }}")
        Text("Role: ${session.role.ifBlank { "—" }}")
        Text("Employee code: ${session.employeeCode.ifBlank { "—" }}")
        TextButton(onClick = onRefresh) { Text("Refresh") }
        OutlinedButton(enabled = !session.busy, onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
            Text("Logout")
        }
    }
}

@Composable
internal fun AdminMetricGrid(items: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) ->
                    Card(
                        modifier = Modifier.weight(1f),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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

internal fun JSONArray?.toObjectList(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).map { getJSONObject(it) }
}

internal fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }
}
