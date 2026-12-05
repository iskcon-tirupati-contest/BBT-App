package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import org.json.JSONObject
import java.util.UUID

@Composable
fun StockTab(
    session: LiveSession,
    onRefresh: () -> Unit,
    onReceive: (JSONObject) -> Unit
) {
    var search by remember { mutableStateOf("") }

    val available = session.stallStock.filter { row ->
        row.optInt("quantity") > 0 && (
            search.isBlank() || listOf("title", "language", "sku", "isbn").any { k ->
                row.optString(k).contains(search, ignoreCase = true)
            }
        )
    }
    val pendingIncoming = session.transfers.filter {
        it.optString("destination_id") == session.stallId &&
            it.isNull("closed_at") &&
            it.optInt("dispatched") > it.optInt("received") + it.optInt("restored")
    }
    val receiptHistory = session.transfers.filter {
        it.optString("destination_id") == session.stallId && it.optInt("received") > 0
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Stock", style = MaterialTheme.typography.headlineMedium)
        if (session.stallId.isEmpty()) {
            Text("Select a stall on Home first.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            return
        }

        OutlinedTextField(
            search,
            { search = it },
            label = { Text("Search available stock") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Text("Available", style = MaterialTheme.typography.titleMedium)
        if (available.isEmpty()) {
            Text("No available stock", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        available.forEach { row ->
            val price = effectivePricePaise(row)
            Text(
                "${row.optString("title")} • ${row.optString("language")} • qty ${row.optInt("quantity")} • " +
                    if (price > 0) formatRupees(price) else "Price not set",
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Text("Pending incoming transfers", style = MaterialTheme.typography.titleMedium)
        if (pendingIncoming.isEmpty()) {
            Text("No pending receipts", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        pendingIncoming.forEach { t ->
            val remaining = t.optInt("dispatched") - t.optInt("received")
            val title = session.bookTitle(t.optString("book_id"))
            var received by remember(t.optString("id"), t.optString("book_id")) {
                mutableStateOf(remaining.toString())
            }
            Text("$title • Pending: $remaining")
            OutlinedTextField(
                received,
                { received = it },
                label = { Text("Quantity received") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                enabled = !session.busy && session.pending.isEmpty() &&
                    session.role in listOf("seller", "stall_manager", "super_admin"),
                onClick = {
                    val q = received.toIntOrNull()?.takeIf { it in 1..remaining }
                        ?: run {
                            session.message = "Invalid receipt quantity"
                            return@Button
                        }
                    onReceive(
                        JSONObject()
                            .put("requestId", UUID.randomUUID().toString())
                            .put("transferId", t.getString("id"))
                            .put("bookId", t.getString("book_id"))
                            .put("quantity", q)
                    )
                }
            ) { Text("Confirm receipt") }
        }

        Text("Receipt history (this stall)", style = MaterialTheme.typography.titleMedium)
        if (receiptHistory.isEmpty()) {
            Text("No receipts yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        receiptHistory.take(40).forEach { t ->
            Text(
                "${session.bookTitle(t.optString("book_id"))} • received ${t.optInt("received")} / dispatched ${t.optInt("dispatched")}",
                style = MaterialTheme.typography.bodySmall
            )
        }

        TextButton(onClick = onRefresh) { Text("Refresh") }
    }
}
