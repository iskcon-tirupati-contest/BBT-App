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
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
fun AdminStallsTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("stall") }
    var renameFor by remember { mutableStateOf<String?>(null) }
    var renameValue by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Places", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Godown and stalls",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text("Add location", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            name,
            { name = it },
            label = { Text("Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = kind == "stall",
                onClick = { kind = "stall" },
                label = { Text("Stall") }
            )
            FilterChip(
                selected = kind == "godown",
                onClick = { kind = "godown" },
                label = { Text("Godown") }
            )
        }
        Button(
            enabled = !session.busy && name.isNotBlank(),
            onClick = {
                run {
                    request(
                        "/locations",
                        session.token,
                        JSONObject().put("name", name.trim()).put("kind", kind)
                    )
                    session.message = "Created $kind: ${name.trim()}"
                    name = ""
                    refreshAll()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Add $kind") }

        Text("Locations", style = MaterialTheme.typography.titleMedium)
        if (session.locations.isEmpty()) {
            Text("No locations", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        session.locations.forEach { loc ->
            val id = loc.optString("id")
            val active = loc.optBoolean("active", true)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(loc.optString("name"), style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${loc.optString("kind")} · ${if (active) "active" else "inactive"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !session.busy && session.pending.isEmpty(),
                            onClick = {
                                renameFor = if (renameFor == id) null else id
                                renameValue = loc.optString("name")
                            }
                        ) { Text(if (renameFor == id) "Cancel" else "Rename") }
                        OutlinedButton(
                            enabled = !session.busy && session.pending.isEmpty(),
                            onClick = {
                                run {
                                    submit(
                                        "/locations/active",
                                        JSONObject()
                                            .put("requestId", UUID.randomUUID().toString())
                                            .put("locationId", id)
                                            .put("active", !active)
                                    )
                                    session.message =
                                        if (active) "Deactivated ${loc.optString("name")}"
                                        else "Activated ${loc.optString("name")}"
                                    refreshAll()
                                }
                            }
                        ) { Text(if (active) "Deactivate" else "Activate") }
                    }
                    if (renameFor == id) {
                        OutlinedTextField(
                            renameValue,
                            { renameValue = it },
                            label = { Text("New name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            enabled = !session.busy && session.pending.isEmpty() && renameValue.isNotBlank(),
                            onClick = {
                                run {
                                    submit(
                                        "/locations/rename",
                                        JSONObject()
                                            .put("requestId", UUID.randomUUID().toString())
                                            .put("locationId", id)
                                            .put("name", renameValue.trim())
                                    )
                                    session.message = "Renamed to ${renameValue.trim()}"
                                    renameFor = null
                                    refreshAll()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Save name") }
                    }
                }
            }
        }

        TextButton(onClick = { run { refreshAll() } }) { Text("Refresh") }
    }
}
