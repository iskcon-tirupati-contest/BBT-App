package com.iskcon.bbt.ui.screens.live

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/*
 * Admin attendance board (inside Allocate): for the chosen day and shift, who opened and closed with photo
 * proof. Times shown are server times; a phone clock that disagrees by more than 2 minutes is flagged.
 */

private val ISTZ: ZoneId = ZoneId.of("Asia/Kolkata")
private val hm = DateTimeFormatter.ofPattern("h:mm a")
private val hms = DateTimeFormatter.ofPattern("h:mm:ss a")
private val AttAmber = Color(0xFFF2A100)

/** Photos already downloaded, so scrolling back does not fetch again. */
private val photoCache = mutableStateMapOf<String, ImageBitmap>()

@Composable
internal fun AttendanceBoard(session: LiveSession, date: LocalDate, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, refreshAll: suspend () -> Unit, inShift: (String) -> Boolean) {
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var viewing by remember { mutableStateOf<Pair<JSONObject, Boolean>?>(null) } // row, checkout?
    LaunchedEffect(date, reload) {
        error = ""
        runCatching { JSONObject(request("/attendance?date=$date", session.token)) }
            .onSuccess { data = it }.onFailure { error = it.message ?: "Could not load attendance" }
    }
    val all = data?.optJSONArray("rows")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
    val rows = all.filter { inShift(it.optString("startsAt")) }
    fun count(vararg st: String) = rows.count { it.optString("status") in st }

    Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CountPill("Present", count("present"), Success)
            CountPill("On duty", count("on_duty"), Navy)
            CountPill("Absent", count("absent", "absent_not_closed"), Danger)
            CountPill("Not yet", count("not_yet"), AttAmber)
            IconButton(onClick = { reload++ }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = Navy) }
        }
        if (error.isNotEmpty()) Text(error, color = Danger)
        if (data != null && rows.isEmpty()) Text("No one is allocated to this shift.", color = Muted2, modifier = Modifier.padding(8.dp))
        if (data == null && error.isEmpty()) repeat(3) { Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(16.dp)).shimmer()) }
        rows.groupBy { it.optString("locationName") }.forEach { (stall, people) ->
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stall, color = Navy, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                people.distinctBy { it.optString("shiftId") }.forEach { s ->
                    key(s.optString("shiftId")) { ShiftSwitchPill(session, s, run, submit) { reload++; refreshAll() } }
                }
            }
            if (!people.first().optBoolean("stallPinned")) Text("Stall not GPS-pinned yet (More → Stalls → Pin here)", color = AttAmber, style = MaterialTheme.typography.labelSmall)
            people.forEachIndexed { i, r -> AttendanceRow(session, r, Modifier.staggerIn(i.coerceAtMost(8), 40)) { out -> viewing = r to out } }
        }
        Spacer(Modifier.height(4.dp))
    }

    viewing?.let { (r, out) -> PhotoViewer(session, r, out) { viewing = null } }
}

@Composable
private fun CountPill(label: String, n: Int, color: Color) {
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.12f)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$n", color = color, fontWeight = FontWeight.Bold)
            Text(" $label", color = color, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun at(o: JSONObject?, key: String = "at"): Instant? =
    o?.optString(key)?.takeIf { it.isNotBlank() && it != "null" }?.let { runCatching { Instant.parse(it) }.getOrNull() }

@Composable
private fun AttendanceRow(session: LiveSession, r: JSONObject, modifier: Modifier, onPhoto: (Boolean) -> Unit) {
    val (label, color) = when (r.optString("status")) {
        "present" -> "Present" to Success
        "on_duty" -> "On duty" to Navy
        "absent_not_closed" -> "Absent • not closed" to Danger
        "absent" -> "Absent" to Danger
        else -> "Not yet" to AttAmber
    }
    val cin = r.optJSONObject("checkin")
    val cout = r.optJSONObject("checkout")
    Surface(shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 2.dp, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.optString("staffName"), color = Navy, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp))
                    RoyalTag(label, color)
                }
                val inLine = at(cin)?.let { t ->
                    val late = r.optInt("lateMinutes")
                    "In ${t.atZone(ISTZ).format(hm)}" + (if (late >= 10) " • $late min late" else "") + distance(cin)
                } ?: "Not opened"
                Text(inLine, color = if (cin == null) Muted2 else Navy, style = MaterialTheme.typography.bodySmall)
                at(cout)?.let { t ->
                    val mins = r.optInt("workedMinutes")
                    Text("Out ${t.atZone(ISTZ).format(hm)} • ${mins / 60} h ${mins % 60} m" + distance(cout) + if (cout.optBoolean("byOther")) " • closed by colleague" else "", color = Navy, style = MaterialTheme.typography.bodySmall)
                }
                listOfNotNull(clockWarning(cin), clockWarning(cout)).firstOrNull()?.let { Text(it, color = Danger, style = MaterialTheme.typography.labelSmall) }
            }
            Thumb(session, cin?.optString("photoId"), "IN") { onPhoto(false) }
            Spacer(Modifier.width(6.dp))
            Thumb(session, cout?.optString("photoId")?.takeIf { it != "null" }, "OUT") { onPhoto(true) }
        }
    }
}

private fun distance(o: JSONObject?): String =
    if (o == null || o.isNull("distanceM")) "" else " • ${o.optInt("distanceM")} m from stall"

/** Phone time far from server time hints at a changed phone clock. */
private fun clockWarning(o: JSONObject?): String? {
    val server = at(o) ?: return null
    val phone = at(o, "deviceTime") ?: return null
    val diff = kotlin.math.abs(server.epochSecond - phone.epochSecond) / 60
    return if (diff >= 2) "Phone clock was off by $diff min" else null
}

@Composable
internal fun Thumb(session: LiveSession, photoId: String?, tag: String, onClick: () -> Unit) {
    val img = rememberPhoto(session, photoId)
    Box(
        Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(GoldSoft.copy(alpha = 0.35f))
            .border(1.dp, Gold.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .then(if (photoId != null) Modifier.bouncyClick(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (img != null) Image(img, contentDescription = "$tag photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else if (photoId != null) Box(Modifier.fillMaxSize().shimmer())
        Text(tag, color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Navy.copy(alpha = if (photoId != null) 0.7f else 0.25f)).padding(vertical = 1.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun rememberPhoto(session: LiveSession, photoId: String?): ImageBitmap? {
    if (photoId == null) return null
    var img by remember(photoId) { mutableStateOf(photoCache[photoId]) }
    LaunchedEffect(photoId) {
        if (img != null) return@LaunchedEffect
        runCatching {
            val bytes = requestBytes("/attendance/photo/$photoId", session.token)
            withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
        }.getOrNull()?.let { photoCache[photoId] = it; img = it }
    }
    return img
}

@Composable
internal fun PhotoViewer(session: LiveSession, r: JSONObject, checkout: Boolean, onClose: () -> Unit) {
    val o = r.optJSONObject(if (checkout) "checkout" else "checkin") ?: return
    val img = rememberPhoto(session, o.optString("photoId"))
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (img != null) Image(img, contentDescription = "Attendance photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            Column(Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.6f)).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${r.optString("staffName")} • ${if (checkout) "Close" else "Open"} Shift", color = Color.White, fontWeight = FontWeight.Bold)
                        Text(r.optString("locationName"), color = GoldSoft, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White) }
                }
                at(o)?.let { Text("Server time: ${it.atZone(ISTZ).format(hms)}", color = Color.White, style = MaterialTheme.typography.bodySmall) }
                at(o, "deviceTime")?.let { Text("Phone time: ${it.atZone(ISTZ).format(hms)}", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall) }
                Text(
                    (if (o.isNull("distanceM")) "Stall not pinned" else "${o.optInt("distanceM")} m from stall") +
                        (if (o.isNull("accuracyM")) "" else " • GPS ±${o.optDouble("accuracyM").toInt()} m"),
                    color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall
                )
                clockWarning(o)?.let { Text(it, color = Color(0xFFFF9C9C), style = MaterialTheme.typography.bodySmall) }
            }
            TextButton(onClick = onClose, modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp)) { Text("Close", color = GoldSoft) }
        }
    }
}
