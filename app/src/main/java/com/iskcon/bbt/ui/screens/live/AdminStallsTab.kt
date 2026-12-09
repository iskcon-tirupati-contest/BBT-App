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
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Success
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
    var radius by remember { mutableStateOf(150) }
    val context = LocalContext.current
    var pinAfterGrant by remember { mutableStateOf<String?>(null) }
    fun pin(id: String, name: String) = run {
        val l = currentFix(context) ?: throw IllegalStateException("Location not found. Turn on GPS, stand at the stall and try again.")
        if (isMock(l)) throw IllegalStateException("Fake GPS detected. Turn off mock location apps.")
        request("/locations/pin", session.token, JSONObject().put("locationId", id).put("latitude", l.latitude).put("longitude", l.longitude)
            .put("accuracyM", l.accuracy.toDouble()).put("radiusM", radius).put("mocked", false))
        session.message = "Pinned $name here (±${l.accuracy.toInt()} m), radius $radius m"
        refreshAll()
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val id = pinAfterGrant
        pinAfterGrant = null
        if (ok && id != null) pin(id, session.locationName(id)) else if (!ok) session.message = "Location permission is needed to pin a stall"
    }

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
                    if (loc.optString("kind") == "stall") {
                        val pinned = !loc.isNull("latitude") && loc.has("latitude")
                        Text(
                            if (pinned) "📍 GPS pinned • ${loc.optInt("geofence_m", 150)} m radius: Open/Close Shift only works at the stall"
                            else "Not pinned: Open/Close Shift accepts any location. Stand at the stall and tap Pin here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (pinned) Success else Danger
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            listOf(100, 150, 300).forEach { r -> FilterChip(selected = radius == r, onClick = { radius = r }, label = { Text("$r m") }) }
                            OutlinedButton(enabled = !session.busy, onClick = {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) pin(id, loc.optString("name"))
                                else { pinAfterGrant = id; locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION) }
                            }) { Text(if (pinned) "Re-pin here" else "Pin here") }
                        }
                    }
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
