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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private data class RoleOption(val label: String, val apiRole: String)

private val createRoles = listOf(
    RoleOption("Staff (seller)", "seller"),
    RoleOption("Stall manager", "stall_manager"),
    RoleOption("Godown manager", "godown_manager")
)

@Composable
fun AdminStaffTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var username by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var roleIdx by remember { mutableStateOf(0) }
    var createLocationIds by remember { mutableStateOf(setOf<String>()) }
    var allocateFor by remember { mutableStateOf<String?>(null) }
    var allocateIds by remember { mutableStateOf(setOf<String>()) }

    val stalls = session.locations.filter { it.optString("kind") == "stall" }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Staff", style = MaterialTheme.typography.headlineMedium)

        Text("Create staff", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            username,
            { username = it },
            label = { Text("Username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            displayName,
            { displayName = it },
            label = { Text("Display name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            password,
            { password = it },
            label = { Text("Password (12+)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        Text("Role", style = MaterialTheme.typography.labelLarge)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            createRoles.forEachIndexed { i, opt ->
                FilterChip(
                    selected = roleIdx == i,
                    onClick = { roleIdx = i },
                    label = { Text(opt.label) }
                )
            }
        }
        Text("Assign stalls (optional)", style = MaterialTheme.typography.labelLarge)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            stalls.forEach { loc ->
                val id = loc.optString("id")
                FilterChip(
                    selected = id in createLocationIds,
                    onClick = {
                        createLocationIds = if (id in createLocationIds) createLocationIds - id
                        else createLocationIds + id
                    },
                    label = { Text(loc.optString("name")) }
                )
            }
        }
        Button(
            enabled = !session.busy && username.isNotBlank() && password.length >= 12,
            onClick = {
                run {
                    val body = JSONObject()
                        .put("username", username.trim())
                        .put("password", password)
                        .put("role", createRoles[roleIdx].apiRole)
                        .put("locationIds", JSONArray(createLocationIds.toList()))
                    if (displayName.isNotBlank()) body.put("displayName", displayName.trim())
                    request("/staff", session.token, body)
                    session.message = "Staff created: ${username.trim()}"
                    username = ""
                    displayName = ""
                    password = ""
                    createLocationIds = emptySet()
                    refreshAll()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Create staff") }

        StaffBulkImport(session = session, run = run, submit = submit, refreshAll = refreshAll)

        Text("Directory", style = MaterialTheme.typography.titleMedium)
        if (session.staff.isEmpty()) {
            Text("No staff loaded", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        session.staff.forEach { member ->
            val id = member.optString("id")
            val role = member.optString("role")
            val active = member.optBoolean("active", true)
            val names = member.optJSONArray("location_names").toStringList()
            val locIds = member.optJSONArray("location_ids").toStringList().toSet()
            val isSelf = id == session.actorId
            val editable = role != "super_admin"

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        member.optString("display_name").ifBlank { member.optString("username") },
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        "@${member.optString("username")} · $role · ${if (active) "active" else "inactive"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        if (names.isEmpty()) "No stalls assigned"
                        else "Stalls: ${names.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall
                    )

                    if (editable) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = !session.busy && session.pending.isEmpty(),
                                onClick = {
                                    allocateFor = if (allocateFor == id) null else id
                                    allocateIds = locIds
                                }
                            ) { Text(if (allocateFor == id) "Cancel allocate" else "Allocate") }
                            OutlinedButton(
                                enabled = !session.busy && session.pending.isEmpty() && !isSelf,
                                onClick = {
                                    run {
                                        submit(
                                            "/staff/active",
                                            JSONObject()
                                                .put("requestId", UUID.randomUUID().toString())
                                                .put("staffId", id)
                                                .put("active", !active)
                                        )
                                        session.message =
                                            if (active) "Deactivated ${member.optString("username")}"
                                            else "Activated ${member.optString("username")}"
                                        refreshAll()
                                    }
                                }
                            ) { Text(if (active) "Deactivate" else "Activate") }
                        }
                    }

                    if (allocateFor == id) {
                        Text("Select stalls", style = MaterialTheme.typography.labelLarge)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            stalls.forEach { loc ->
                                val lid = loc.optString("id")
                                FilterChip(
                                    selected = lid in allocateIds,
                                    onClick = {
                                        allocateIds = if (lid in allocateIds) allocateIds - lid
                                        else allocateIds + lid
                                    },
                                    label = { Text(loc.optString("name")) }
                                )
                            }
                        }
                        Button(
                            enabled = !session.busy && session.pending.isEmpty(),
                            onClick = {
                                run {
                                    submit(
                                        "/staff/locations",
                                        JSONObject()
                                            .put("requestId", UUID.randomUUID().toString())
                                            .put("staffId", id)
                                            .put("locationIds", JSONArray(allocateIds.toList()))
                                    )
                                    session.message = "Updated locations for ${member.optString("username")}"
                                    allocateFor = null
                                    refreshAll()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Save locations") }
                    }
                }
            }
        }

        TextButton(onClick = { run { refreshAll() } }) { Text("Refresh") }
    }
}
