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
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@Composable
fun AdminShiftsTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    val ist = ZoneId.of("Asia/Kolkata")
    val today = remember { LocalDate.now(ist).toString() }
    val stalls = session.locations.filter { it.optString("kind") == "stall" }

    var createStallId by remember { mutableStateOf("") }
    var businessDate by remember { mutableStateOf(today) }
    var startTime by remember { mutableStateOf("09:00") }
    var endTime by remember { mutableStateOf("21:00") }

    var assignShiftId by remember { mutableStateOf<String?>(null) }
    var assignMemberIds by remember { mutableStateOf(setOf<String>()) }
    var closeShiftId by remember { mutableStateOf<String?>(null) }
    var countedCash by remember { mutableStateOf("") }
    var declaredUpi by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Shifts", style = MaterialTheme.typography.headlineMedium)

        Text("Create shift", style = MaterialTheme.typography.titleMedium)
        Text("Stall", style = MaterialTheme.typography.labelLarge)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            stalls.forEach { loc ->
                val id = loc.optString("id")
                FilterChip(
                    selected = createStallId == id,
                    onClick = { createStallId = id },
                    label = { Text(loc.optString("name")) }
                )
            }
        }
        OutlinedTextField(
            businessDate,
            { businessDate = it },
            label = { Text("Business date (yyyy-MM-dd)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                startTime,
                { startTime = it },
                label = { Text("Start HH:mm") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                endTime,
                { endTime = it },
                label = { Text("End HH:mm") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Button(
            enabled = !session.busy && session.pending.isEmpty() && createStallId.isNotBlank(),
            onClick = {
                val startsAt = toIstIso(businessDate, startTime)
                val endsAt = toIstIso(businessDate, endTime)
                if (startsAt == null || endsAt == null) {
                    session.message = "Invalid date/time (use yyyy-MM-dd and HH:mm)"
                    return@Button
                }
                run {
                    submit(
                        "/shifts",
                        JSONObject()
                            .put("requestId", UUID.randomUUID().toString())
                            .put("locationId", createStallId)
                            .put("businessDate", businessDate.trim())
                            .put("startsAt", startsAt)
                            .put("endsAt", endsAt)
                    )
                    session.message = "Shift scheduled for $businessDate"
                    refreshAll()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Create shift") }

        Text("Shift list", style = MaterialTheme.typography.titleMedium)
        if (session.shifts.isEmpty()) {
            Text("No shifts", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        session.shifts.forEach { shift ->
            val id = shift.optString("id")
            val status = shift.optString("status")
            val members = shift.optJSONArray("member_usernames").toStringList()
            val memberIds = shift.optJSONArray("member_ids").toStringList().toSet()
            val locationId = shift.optString("location_id")

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "${shift.optString("location_name")} · ${shift.optString("business_date")}",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        "Status: $status",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        if (members.isEmpty()) "No members"
                        else "Members: ${members.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (status == "scheduled") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = !session.busy && session.pending.isEmpty(),
                                onClick = {
                                    assignShiftId = if (assignShiftId == id) null else id
                                    assignMemberIds = memberIds
                                    closeShiftId = null
                                }
                            ) { Text(if (assignShiftId == id) "Cancel assign" else "Assign") }
                            OutlinedButton(
                                enabled = !session.busy && session.pending.isEmpty(),
                                onClick = {
                                    run {
                                        submit(
                                            "/shifts/open",
                                            JSONObject()
                                                .put("requestId", UUID.randomUUID().toString())
                                                .put("shiftId", id)
                                        )
                                        session.message = "Shift opened"
                                        refreshAll()
                                    }
                                }
                            ) { Text("Open") }
                        }
                    }

                    if (status == "open") {
                        OutlinedButton(
                            enabled = !session.busy && session.pending.isEmpty(),
                            onClick = {
                                closeShiftId = if (closeShiftId == id) null else id
                                assignShiftId = null
                                countedCash = ""
                                declaredUpi = ""
                            }
                        ) { Text(if (closeShiftId == id) "Cancel close" else "Close shift") }
                    }

                    if (assignShiftId == id) {
                        val eligible = session.staff.filter { s ->
                            s.optBoolean("active", true) &&
                                s.optString("role") in listOf("seller", "stall_manager") &&
                                s.optJSONArray("location_ids").toStringList().contains(locationId)
                        }
                        Text("Select members for this stall", style = MaterialTheme.typography.labelLarge)
                        if (eligible.isEmpty()) {
                            Text("No eligible staff at this stall", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            eligible.forEach { s ->
                                val sid = s.optString("id")
                                FilterChip(
                                    selected = sid in assignMemberIds,
                                    onClick = {
                                        assignMemberIds = if (sid in assignMemberIds) assignMemberIds - sid
                                        else assignMemberIds + sid
                                    },
                                    label = {
                                        Text(s.optString("display_name").ifBlank { s.optString("username") })
                                    }
                                )
                            }
                        }
                        Button(
                            enabled = !session.busy && session.pending.isEmpty() && assignMemberIds.isNotEmpty(),
                            onClick = {
                                run {
                                    submit(
                                        "/shifts/members",
                                        JSONObject()
                                            .put("requestId", UUID.randomUUID().toString())
                                            .put("shiftId", id)
                                            .put("staffIds", JSONArray(assignMemberIds.toList()))
                                    )
                                    session.message = "Members updated"
                                    assignShiftId = null
                                    refreshAll()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Save members") }
                    }

                    if (closeShiftId == id) {
                        OutlinedTextField(
                            countedCash,
                            { countedCash = it },
                            label = { Text("Counted cash (₹)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            declaredUpi,
                            { declaredUpi = it },
                            label = { Text("Declared UPI (₹)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            enabled = !session.busy && session.pending.isEmpty(),
                            onClick = {
                                val cashPaise = rupeesToPaise(countedCash)
                                val upiPaise = rupeesToPaise(declaredUpi)
                                if (cashPaise == null || upiPaise == null) {
                                    session.message = "Enter valid rupee amounts"
                                    return@Button
                                }
                                run {
                                    submit(
                                        "/shifts/close",
                                        JSONObject()
                                            .put("requestId", UUID.randomUUID().toString())
                                            .put("shiftId", id)
                                            .put("countedCashPaise", cashPaise)
                                            .put("declaredUpiPaise", upiPaise)
                                    )
                                    session.message = "Shift closed"
                                    closeShiftId = null
                                    refreshAll()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Confirm close") }
                    }
                }
            }
        }

        TextButton(onClick = { run { refreshAll() } }) { Text("Refresh") }
    }
}

internal fun toIstIso(date: String, hhmm: String): String? {
    val d = date.trim()
    val t = hhmm.trim()
    if (!Regex("""^\d{4}-\d{2}-\d{2}$""").matches(d)) return null
    if (!Regex("""^\d{2}:\d{2}$""").matches(t)) return null
    return "${d}T${t}:00+05:30"
}

internal fun rupeesToPaise(raw: String): Int? {
    val v = raw.trim().toDoubleOrNull() ?: return null
    if (v < 0) return null
    val paise = Math.round(v * 100.0)
    if (paise > Int.MAX_VALUE) return null
    return paise.toInt()
}
