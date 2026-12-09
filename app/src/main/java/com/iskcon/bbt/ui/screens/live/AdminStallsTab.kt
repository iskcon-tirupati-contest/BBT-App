package com.iskcon.bbt.ui.screens.live

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Warehouse
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyMid
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONObject
import java.util.UUID

/** Godown and stalls: add, rename, activate, and pin each stall's GPS position for Open/Close Shift. */
@Composable
fun AdminStallsTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<JSONObject?>(null) }
    var radius by remember { mutableStateOf(mapOf<String, Int>()) }
    val context = LocalContext.current
    var pinAfterGrant by remember { mutableStateOf<String?>(null) }
    fun radiusFor(loc: JSONObject) = radius[loc.optString("id")] ?: loc.optInt("geofence_m", 150).takeIf { it > 0 } ?: 150
    fun pin(id: String, name: String) = run {
        val r = session.locations.firstOrNull { it.optString("id") == id }?.let(::radiusFor) ?: 150
        val l = currentFix(context) ?: throw IllegalStateException("Location not found. Turn on GPS, stand at the stall and try again.")
        if (isMock(l)) throw IllegalStateException("Fake GPS detected. Turn off mock location apps.")
        request("/locations/pin", session.token, JSONObject().put("locationId", id).put("latitude", l.latitude).put("longitude", l.longitude)
            .put("accuracyM", l.accuracy.toDouble()).put("radiusM", r).put("mocked", false))
        session.message = "Pinned $name here (±${l.accuracy.toInt()} m), radius $r m"
        refreshAll()
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val id = pinAfterGrant
        pinAfterGrant = null
        if (ok && id != null) pin(id, session.locationName(id)) else if (!ok) session.message = "Location permission is needed to pin a stall"
    }
    fun askPin(id: String, name: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) pin(id, name)
        else { pinAfterGrant = id; locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION) }
    }

    val stalls = session.locations.filter { it.optString("kind") == "stall" }
    val godowns = session.locations.filter { it.optString("kind") == "godown" }
    val pinned = stalls.count { it.has("latitude") && !it.isNull("latitude") }

    Column(Modifier.fillMaxSize().background(Ivory).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        RoyalHero(
            "Places", "${stalls.size} stalls • ${godowns.size} godown${if (godowns.size == 1) "" else "s"}",
            sub = if (pinned < stalls.size) "${stalls.size - pinned} stall(s) not GPS-pinned yet" else "All stalls GPS-pinned",
            figures = listOf(
                "Active" to session.locations.count { it.optBoolean("active", true) }.toString(),
                "Pinned" to "$pinned/${stalls.size}",
                "With UPI QR" to stalls.count { s -> session.qrs.any { it.optString("location_id") == s.optString("id") } }.toString()
            )
        )
        SaffronButton("Add stall or godown", enabled = !session.busy, onClick = { adding = true }, modifier = Modifier.fillMaxWidth(), icon = Icons.Filled.Add)

        if (godowns.isNotEmpty()) SectionTitle("Godown")
        godowns.forEach { loc -> PlaceCard(session, loc, null, onRename = { renaming = loc }, onToggle = { toggle(session, run, submit, refreshAll, loc) }) }
        SectionTitle("Stalls")
        if (stalls.isEmpty()) RoyalEmpty(Icons.Filled.Storefront, "No stalls yet")
        stalls.forEach { loc ->
            PlaceCard(
                session, loc,
                pinBlock = {
                    val r = radiusFor(loc)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Radius", color = Muted2, style = MaterialTheme.typography.labelMedium)
                        listOf(100, 150, 300).forEach { v -> AdminChip("$v m", r == v) { radius = radius + (loc.optString("id") to v) } }
                    }
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp), color = Navy,
                        modifier = Modifier.fillMaxWidth().bouncyClick(enabled = !session.busy) { askPin(loc.optString("id"), loc.optString("name")) }
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            Icon(Icons.Filled.MyLocation, contentDescription = null, tint = Gold, modifier = Modifier.size(18.dp))
                            Text(if (loc.has("latitude") && !loc.isNull("latitude")) "  Re-pin here (stand at the stall)" else "  Pin here (stand at the stall)", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }
                },
                onRename = { renaming = loc },
                onToggle = { toggle(session, run, submit, refreshAll, loc) }
            )
        }
        Spacer(Modifier.height(16.dp))
    }

    if (adding) AddPlaceDialog(onDismiss = { adding = false }) { name, kind ->
        run {
            request("/locations", session.token, JSONObject().put("name", name).put("kind", kind))
            session.message = "Created $kind: $name"
            adding = false
            refreshAll()
        }
    }
    renaming?.let { loc ->
        var value by remember(loc) { mutableStateOf(loc.optString("name")) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            icon = { Icon(Icons.Filled.Edit, contentDescription = null, tint = Saffron) },
            title = { Text("Rename", color = Navy) },
            text = { RoyalField(value, { value = it }, "New name") },
            confirmButton = {
                TextButton(enabled = value.isNotBlank() && !session.busy, onClick = {
                    run {
                        submit("/locations/rename", JSONObject().put("requestId", UUID.randomUUID().toString()).put("locationId", loc.optString("id")).put("name", value.trim()))
                        session.message = "Renamed to ${value.trim()}"
                        renaming = null
                        refreshAll()
                    }
                }) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel", color = Muted2) } }
        )
    }
}

private fun toggle(session: LiveSession, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, refreshAll: suspend () -> Unit, loc: JSONObject) {
    val active = loc.optBoolean("active", true)
    run {
        submit("/locations/active", JSONObject().put("requestId", UUID.randomUUID().toString()).put("locationId", loc.optString("id")).put("active", !active))
        session.message = if (active) "Deactivated ${loc.optString("name")}" else "Activated ${loc.optString("name")}"
        refreshAll()
    }
}

@Composable
private fun PlaceCard(session: LiveSession, loc: JSONObject, pinBlock: (@Composable () -> Unit)?, onRename: () -> Unit, onToggle: () -> Unit) {
    val active = loc.optBoolean("active", true)
    val stall = loc.optString("kind") == "stall"
    val pinned = loc.has("latitude") && !loc.isNull("latitude")
    val hasQr = session.qrs.any { it.optString("location_id") == loc.optString("id") }
    RoyalCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(if (stall) listOf(Saffron, Color(0xFFC2471A)) else listOf(NavyMid, Navy))),
                contentAlignment = Alignment.Center
            ) { Icon(if (stall) Icons.Filled.Storefront else Icons.Filled.Warehouse, contentDescription = null, tint = Color.White) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(loc.optString("name"), color = Navy, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoyalTag(if (active) "Active" else "Inactive", if (active) Success else Danger)
                    if (stall) RoyalTag(if (hasQr) "UPI QR" else "No UPI QR", if (hasQr) Navy else Muted2)
                }
            }
        }
        if (stall) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (pinned) Icons.Filled.LocationOn else Icons.Filled.LocationOff, contentDescription = null, tint = if (pinned) Success else Danger, modifier = Modifier.size(16.dp))
                Text(
                    if (pinned) " GPS pinned • ${loc.optInt("geofence_m", 150)} m: Open/Close Shift only works at the stall"
                    else " Not pinned: Open/Close Shift accepts any location",
                    color = if (pinned) Success else Danger, style = MaterialTheme.typography.labelMedium
                )
            }
            Spacer(Modifier.height(8.dp))
            pinBlock?.invoke()
        }
        Spacer(Modifier.height(4.dp))
        Row {
            TextButton(enabled = !session.busy && session.pending.isEmpty(), onClick = onRename) { Text("Rename", color = Navy) }
            Spacer(Modifier.width(4.dp))
            TextButton(enabled = !session.busy && session.pending.isEmpty(), onClick = onToggle) { Text(if (active) "Deactivate" else "Activate", color = if (active) Danger else Success) }
        }
    }
}

@Composable
private fun AddPlaceDialog(onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("stall") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Add, contentDescription = null, tint = Saffron) },
        title = { Text("Add a place", color = Navy) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RoyalField(name, { name = it }, "Name")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdminChip("Stall", kind == "stall") { kind = "stall" }
                    AdminChip("Godown", kind == "godown") { kind = "godown" }
                }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), kind) }) { Text("Add $kind", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted2) } }
    )
}
