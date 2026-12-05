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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun AdminStockTab(
    session: LiveSession,
    onRefresh: () -> Unit
) {
    var filterId by remember { mutableStateOf("all") }
    var search by remember { mutableStateOf("") }

    val locationById = remember(session.locations) {
        session.locations.associateBy { it.optString("id") }
    }

    val filtered = session.stock.filter { row ->
        val locId = row.optString("location_id")
        val loc = locationById[locId]
        val matchesFilter = when (filterId) {
            "all" -> true
            "godown" -> loc?.optString("kind") == "godown"
            else -> locId == filterId
        }
        if (!matchesFilter) return@filter false
        if (search.isBlank()) return@filter true
        listOf("title", "sku", "isbn", "language").any { k ->
            row.optString(k).contains(search, ignoreCase = true)
        }
    }
    val totalQty = filtered.sumOf { it.optInt("quantity") }
    val totalValue = filtered.sumOf { it.optInt("quantity").toLong() * effectivePricePaise(it) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Stock", style = MaterialTheme.typography.headlineMedium)

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = filterId == "all",
                onClick = { filterId = "all" },
                label = { Text("All") }
            )
            FilterChip(
                selected = filterId == "godown",
                onClick = { filterId = "godown" },
                label = { Text("Godown") }
            )
            session.locations.filter { it.optString("kind") == "stall" }.forEach { loc ->
                val id = loc.optString("id")
                FilterChip(
                    selected = filterId == id,
                    onClick = { filterId = id },
                    label = { Text(loc.optString("name")) }
                )
            }
        }

        OutlinedTextField(
            search,
            { search = it },
            label = { Text("Search title / SKU / ISBN / language") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            "Rows ${filtered.size} · Qty $totalQty · Value ${formatRupees(totalValue)}",
            style = MaterialTheme.typography.titleSmall
        )

        if (filtered.isEmpty()) {
            Text("No stock for this filter", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        filtered.sortedBy { it.optString("title") }.forEach { row ->
            val loc = locationById[row.optString("location_id")]
            val price = effectivePricePaise(row)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(row.optString("title"), style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${loc?.optString("name").orEmpty().ifBlank { row.optString("location_id") }} · " +
                            "${row.optString("language")} · qty ${row.optInt("quantity")} · " +
                            if (price > 0) formatRupees(price) else "Unpriced",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val sku = row.optString("sku")
                    if (sku.isNotBlank()) {
                        Text("SKU $sku", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        TextButton(onClick = onRefresh) { Text("Refresh") }
    }
}
