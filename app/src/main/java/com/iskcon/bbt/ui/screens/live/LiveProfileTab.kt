package com.iskcon.bbt.ui.screens.live

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import org.json.JSONObject

@Composable
fun ProfileTab(
    session: LiveSession,
    prefs: SharedPreferences,
    refreshAll: suspend () -> Unit,
    run: (suspend () -> Unit) -> Unit,
    onLogout: () -> Unit
) {
    val stallName = session.stallLocations
        .firstOrNull { it.optString("id") == session.stallId }
        ?.optString("name")
        ?: session.stallId.ifBlank { "None selected" }
    val shift = session.openShift
    val reason = session.shiftUnavailableReason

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
        Text("Selected stall: $stallName")
        ShiftStatusBanner(shift = shift, reason = reason, assigned = session.assignedToShift)
        if (shift != null) {
            Text("Business date: ${shift.optString("business_date")}")
            Text("Shift status: ${shift.optString("status")}")
        }

        if (session.pending.isNotEmpty()) {
            Text(
                "Unresolved transaction. Do not record it again as a new sale.",
                color = Danger,
                style = MaterialTheme.typography.titleMedium
            )
            Button(
                enabled = !session.busy,
                onClick = {
                    run {
                        val p = JSONObject(session.pending)
                        if (p.getString("actor") != session.actorId) {
                            throw IllegalStateException("Original employee must log in")
                        }
                        request(p.getString("path"), session.token, p.getJSONObject("payload"))
                        if (!prefs.edit().remove("body").commit()) {
                            throw IllegalStateException("Unable to clear request")
                        }
                        session.pending = ""
                        session.message = "Transaction confirmed"
                        refreshAll()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Retry same transaction") }

            OutlinedButton(
                enabled = !session.busy,
                onClick = {
                    run {
                        val p = JSONObject(session.pending)
                        if (p.getString("actor") != session.actorId) {
                            throw IllegalStateException("Original employee required")
                        }
                        try {
                            request(p.getString("path"), session.token, p.getJSONObject("payload"))
                            session.message = "Transaction confirmed"
                        } catch (e: ApiError) {
                            if (e.status != 409 && e.status != 400) throw e
                            session.message = "Server rejected transaction; contact manager if uncertain"
                        }
                        if (!prefs.edit().remove("body").commit()) {
                            throw IllegalStateException("Unable to clear request")
                        }
                        session.pending = ""
                        refreshAll()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Resolve rejected request") }
        }

        TextButton(onClick = { run { refreshAll() } }) { Text("Refresh profile data") }
        OutlinedButton(enabled = !session.busy, onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
            Text("Logout")
        }
    }
}
