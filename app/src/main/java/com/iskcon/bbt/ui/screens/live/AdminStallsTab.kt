package com.iskcon.bbt.ui.screens.live

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import com.iskcon.bbt.ui.theme.GoldSoft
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
        MoreHero(
            kicker = "Our places", value = stalls.size.toLong(), unit = "stall${if (stalls.size == 1) "" else "s"}",
            action = "Add place", actionIcon = Icons.Filled.Add, onAction = { if (!session.busy) adding = true },
            figures = listOf(
                HeroFigure(godowns.size.toLong(), "godown"),
                HeroFigure(0, "pinned", text = "$pinned/${stalls.size}"),
                HeroFigure(stalls.count { s -> stallQr(session, s.optString("id")) != null }.toLong(), "UPI QR")
            ),
            note = if (pinned < stalls.size) "${stalls.size - pinned} stall(s) not GPS-pinned yet" else null,
            modifier = Modifier.staggerIn(0)
        )

        if (godowns.isNotEmpty()) PlaceHeading("Godown", godowns.size)
        godowns.forEachIndexed { i, loc -> PlaceCard(session, loc, null, Modifier.staggerIn(i + 1, 50), onRename = { renaming = loc }, onToggle = { toggle(session, run, submit, refreshAll, loc) }) }
        PlaceHeading("Stalls", stalls.size)
        if (stalls.isEmpty()) RoyalEmpty(Icons.Filled.Storefront, "No stalls yet")
        stalls.forEachIndexed { i, loc ->
            PlaceCard(
                session, loc, modifier = Modifier.staggerIn((i + godowns.size + 1).coerceAtMost(12), 50),
                pinBlock = {
                    StallQrBlock(session, loc, run, refreshAll)
                    Spacer(Modifier.height(10.dp))
                    val r = radiusFor(loc)
                    val radii = listOf(100, 150, 300)
                    Text("Geofence radius", color = Muted2, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(4.dp))
                    RoyalSegmented(radii.map { "$it m" }, radii.indexOf(r).coerceAtLeast(0), { radius = radius + (loc.optString("id") to radii[it]) })
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(RoyalNavy).shine(periodMs = 4200, alpha = 0.10f)
                            .bouncyClick(enabled = !session.busy) { askPin(loc.optString("id"), loc.optString("name")) }
                    ) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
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
        RoyalDialog(
            kicker = "Rename", title = loc.optString("name"), onDismiss = { renaming = null },
            confirm = "Save", confirmEnabled = value.isNotBlank() && !session.busy,
            onConfirm = {
                run {
                    submit("/locations/rename", JSONObject().put("requestId", UUID.randomUUID().toString()).put("locationId", loc.optString("id")).put("name", value.trim()))
                    session.message = "Renamed to ${value.trim()}"
                    renaming = null
                    refreshAll()
                }
            },
            headerExtra = { PlaceBadge(loc.optString("kind") == "stall", 48.dp) }
        ) {
            RoyalField(value, { value = it }, "New name")
        }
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
private fun PlaceHeading(title: String, count: Int) {
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Navy, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
        Text("  $count", color = Gold, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
        Box(Modifier.weight(1f).padding(start = 10.dp).height(1.dp).background(Brush.horizontalGradient(listOf(Gold, Color.Transparent))))
    }
}

@Composable
private fun PlaceBadge(stall: Boolean, size: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(16.dp))
            .background(if (stall) Brush.linearGradient(listOf(Saffron, Color(0xFFC2471A))) else Brush.linearGradient(listOf(NavyMid, Navy)))
            .border(1.5.dp, Gold, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center
    ) { Icon(if (stall) Icons.Filled.Storefront else Icons.Filled.Warehouse, contentDescription = null, tint = Color.White) }
}

@Composable
private fun PlaceCard(session: LiveSession, loc: JSONObject, pinBlock: (@Composable () -> Unit)?, modifier: Modifier = Modifier, onRename: () -> Unit, onToggle: () -> Unit) {
    val active = loc.optBoolean("active", true)
    val stall = loc.optString("kind") == "stall"
    val pinned = loc.has("latitude") && !loc.isNull("latitude")
    val hasQr = stallQr(session, loc.optString("id")) != null
    val canAct = !session.busy && session.pending.isEmpty()
    var confirmOff by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(22.dp), color = Color.White, shadowElevation = 2.dp, border = BorderStroke(0.5.dp, GoldSoft),
        modifier = modifier.fillMaxWidth().graphicsLayer { alpha = if (active) 1f else 0.7f }
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlaceBadge(stall, 46.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(loc.optString("name"), color = Navy, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (active) PulseDot(Success, 7.dp)
                        Text(if (active) "Active" else "Inactive", color = if (active) Success else Danger, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        if (stall) RoyalTag(if (hasQr) "QR added" else "No QR", if (hasQr) Navy else Muted2)
                    }
                }
                Switch(
                    checked = active, enabled = canAct,
                    onCheckedChange = { on -> if (on) onToggle() else confirmOff = true },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Success)
                )
            }
            if (stall) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp), color = (if (pinned) Success else Danger).copy(alpha = 0.07f),
                    border = BorderStroke(0.6.dp, (if (pinned) Success else Danger).copy(alpha = 0.3f)), modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (pinned) Icons.Filled.LocationOn else Icons.Filled.LocationOff, contentDescription = null, tint = if (pinned) Success else Danger, modifier = Modifier.size(16.dp))
                        Text(
                            if (pinned) " GPS pinned • ${loc.optInt("geofence_m", 150)} m: shifts open only at the stall"
                            else " Not pinned: shifts open from any location",
                            color = if (pinned) Success else Danger, style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                pinBlock?.invoke()
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconPill(Icons.Filled.Edit, "Rename", enabled = canAct, onClick = onRename)
            }
        }
    }
    if (confirmOff) RoyalDialog(
        kicker = if (stall) "Stall" else "Godown", title = "Deactivate ${loc.optString("name")}?", onDismiss = { confirmOff = false },
        confirm = "Deactivate", onConfirm = { confirmOff = false; onToggle() }
    ) {
        Text("It will be hidden from shifts and selling. Its history stays, and you can switch it back on any time.", color = Muted2)
    }
}

@Composable
private fun AddPlaceDialog(onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("stall") }
    RoyalDialog(
        kicker = "New place", title = name.ifBlank { if (kind == "stall") "New stall" else "New godown" }, onDismiss = onDismiss,
        confirm = "Add $kind", confirmEnabled = name.isNotBlank(), onConfirm = { onSave(name.trim(), kind) },
        headerExtra = { PlaceBadge(kind == "stall", 52.dp) }
    ) {
        RoyalSegmented(listOf("Stall", "Godown"), if (kind == "stall") 0 else 1, { kind = if (it == 0) "stall" else "godown" })
        RoyalField(name, { name = it }, "Name")
    }
}
