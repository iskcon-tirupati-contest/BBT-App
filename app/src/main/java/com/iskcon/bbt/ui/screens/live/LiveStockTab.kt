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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Stall staff: available stock, incoming challans to receive, and returns to the godown. */
@Composable
fun StockTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var showReturn by remember { mutableStateOf(false) }
    var returnNotes by remember { mutableStateOf("") }
    val returnLines = remember(session.stallId) { mutableStateListOf<LineDraft>() }

    val available = session.stallStock.filter { row ->
        row.optInt("quantity") > 0 && (
            search.isBlank() || listOf("title", "language", "sku", "isbn").any { k ->
                row.optString(k).contains(search, ignoreCase = true)
            }
        )
    }.sortedBy { it.optString("title") }
    val challans = groupChallans(session.transfers)
    val incoming = challans.filter { it.first.optString("destination_id") == session.stallId && it.first.isNull("closed_at") }
    val outgoingOpen = challans.filter { it.first.optString("source_id") == session.stallId && it.first.isNull("closed_at") }
    val history = challans.filter {
        (it.first.optString("destination_id") == session.stallId || it.first.optString("source_id") == session.stallId) && !it.first.isNull("closed_at")
    }
    val godowns = session.directory.filter { it.optString("kind") == "godown" }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Stock", style = MaterialTheme.typography.headlineMedium)
        if (session.stallId.isEmpty()) {
            Muted("Select a stall on Home first.")
            return@Column
        }

        SectionTitle("Incoming challans (${incoming.size})")
        if (incoming.isEmpty()) Muted("Nothing waiting to be received")
        incoming.forEach { (header, lines) ->
            ChallanCard(session, header, lines, canReceive = true, run = run, submit = submit, refreshAll = refreshAll)
        }

        SectionTitle("Available (${available.size} titles)")
        OutlinedTextField(search, { search = it }, label = { Text("Search available stock") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (available.isEmpty()) Muted("No available stock")
        available.forEach { row ->
            val price = effectivePricePaise(row)
            Text(
                "${row.optString("title")} • ${row.optString("language")} • qty ${row.optInt("quantity")} • " +
                    if (price > 0) formatRupees(price) else "Price not set",
                style = MaterialTheme.typography.bodyMedium
            )
        }

        SectionTitle("Return to godown")
        if (!showReturn) {
            TextButton(onClick = { showReturn = true }) { Text("Start a return") }
        } else if (godowns.isEmpty()) {
            Muted("Godown not found. Refresh and try again.")
        } else {
            val godownId = godowns.first().optString("id")
            Muted("Books leave this stall now; the godown confirms receipt. Going to: ${godowns.first().optString("name")}")
            BookLinePicker(bookOptionsFromStock(session, session.stallId), returnLines)
            OutlinedTextField(returnNotes, { returnNotes = it }, label = { Text("Reason (damaged, slow-moving…)") }, modifier = Modifier.fillMaxWidth())
            Button(
                enabled = !session.busy && session.pending.isEmpty() && returnLines.isNotEmpty(),
                onClick = {
                    val arr = linesToJson(session, returnLines) ?: return@Button
                    val body = JSONObject().put("requestId", newRequestId()).put("sourceId", session.stallId)
                        .put("destinationId", godownId).put("notes", returnNotes.trim()).put("lines", arr)
                    run {
                        val r = submit("/transfers/batch", body)
                        session.message = "Return challan #${r.optLong("challanNo")} sent to godown"
                        returnLines.clear(); returnNotes = ""; showReturn = false
                        refreshAll()
                    }
                }
            ) { Text("Send return") }
            TextButton(onClick = { showReturn = false; returnLines.clear() }) { Text("Cancel") }
        }

        if (outgoingOpen.isNotEmpty()) {
            SectionTitle("Sent, awaiting godown (${outgoingOpen.size})")
            outgoingOpen.forEach { (header, lines) ->
                ChallanCard(session, header, lines, canReceive = false, run = run, submit = submit, refreshAll = refreshAll)
            }
        }

        SectionTitle("Recent challans")
        if (history.isEmpty()) Muted("No completed challans yet")
        history.take(20).forEach { (header, lines) ->
            Muted(
                "${istTime(header.optString("created_at"))} • ${header.optString("source_name")} → ${header.optString("destination_name")} • " +
                    "${lines.sumOf { it.optInt("received") }}/${lines.sumOf { it.optInt("dispatched") }} received"
            )
        }

        TextButton(onClick = { run { refreshAll() } }) { Text("Refresh") }
    }
}
