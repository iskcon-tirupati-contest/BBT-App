package com.iskcon.bbt.ui.screens.live

import androidx.compose.material3.OutlinedButton
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.coroutines.resume

/*
 * Open Shift / Close Shift for staff (see backend/src/attendance.ts for the rules).
 * Times come from the server clock (serverOffsetMs), the camera is live only (no gallery), every photo is
 * stamped with date, time, stall and GPS in the bottom-right corner, and fake-GPS fixes are refused.
 */

/** One Open or Close in progress. Cash fields are set when this person is the last to close the stall. */
data class AttendanceAction(val shift: JSONObject, val closing: Boolean, val countedCashPaise: Long? = null, val declaredUpiPaise: Long? = null)

private val IST: ZoneId = ZoneId.of("Asia/Kolkata")
private val timeFmt = DateTimeFormatter.ofPattern("h:mm a")

private fun instant(s: JSONObject, key: String): Instant? =
    s.optString(key).takeIf { it.isNotBlank() && it != "null" }?.let { runCatching { Instant.parse(it) }.getOrNull() }

private fun clock(i: Instant?): String = i?.atZone(IST)?.format(timeFmt) ?: ""

internal fun inText(ms: Long): String {
    val m = (ms / 60000).coerceAtLeast(0)
    return when { m >= 60 -> "${m / 60} h ${m % 60} m"; m >= 1 -> "$m min"; else -> "less than a minute" }
}

fun serverNow(session: LiveSession): Long = System.currentTimeMillis() + session.serverOffsetMs

/** Same phases as the server, worked out on server time so buttons unlock exactly on time. */
fun attendancePhase(s: JSONObject, now: Long): String {
    val start = instant(s, "startsAt")?.toEpochMilli() ?: return s.optString("phase")
    val end = instant(s, "endsAt")?.toEpochMilli() ?: return s.optString("phase")
    val deadline = instant(s, "closeDeadline")?.toEpochMilli() ?: Long.MAX_VALUE
    return when {
        instant(s, "checkoutAt") != null -> "done"
        s.optString("phase") == "auto_closed" -> "auto_closed"
        instant(s, "checkinAt") != null -> if (now < end) "on_duty" else if (now < deadline) "can_close" else "auto_closed"
        now < start -> "before"
        now < end -> "can_open"
        else -> "missed"
    }
}

suspend fun refreshAttendance(session: LiveSession) {
    val sent = System.currentTimeMillis()
    val r = JSONObject(request("/attendance/me", session.token))
    val got = System.currentTimeMillis()
    runCatching { Instant.parse(r.optString("serverTime")).toEpochMilli() }.getOrNull()?.let { session.serverOffsetMs = it - (sent + got) / 2 }
    session.attendance = r
}

/** The stall the worker should be on now (today's shift they can open or are working), if any. */
fun attendanceStall(session: LiveSession): String? {
    val list = session.attendance?.optJSONArray("shifts") ?: return null
    val now = serverNow(session)
    return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
        .firstOrNull { attendancePhase(it, now) in setOf("can_open", "on_duty", "can_close") }
        ?.optString("locationId")?.takeIf { it.isNotBlank() }
}

// ------------------------------------------------------------------ dashboard banner

@Composable
fun ShiftAttendanceBanner(session: LiveSession, modifier: Modifier = Modifier) {
    val list = session.attendance?.optJSONArray("shifts") ?: return
    val shifts = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
    var now by remember { mutableLongStateOf(serverNow(session)) }
    LaunchedEffect(session.serverOffsetMs) { while (true) { now = serverNow(session); delay(5000) } }
    if (shifts.isEmpty()) {
        Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = Color.White, border = BorderStroke(1.dp, GoldSoft)) {
            Text("No shift allocated to you today", color = Navy, modifier = Modifier.padding(16.dp))
        }
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        shifts.forEach { s -> ShiftCardBanner(session, s, attendancePhase(s, now), now) }
    }
}

@Composable
private fun ShiftCardBanner(session: LiveSession, s: JSONObject, phase: String, now: Long) {
    val start = instant(s, "startsAt"); val end = instant(s, "endsAt")
    val inAt = instant(s, "checkinAt"); val outAt = instant(s, "checkoutAt")
    val bad = phase == "missed" || phase == "auto_closed"
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(if (bad) listOf(Color(0xFF4A1020), Color(0xFF2A0A14)) else listOf(NavyDeep, Navy)))
            .border(1.dp, Gold.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
    ) {
        RotatingMandala(Modifier.size(150.dp).align(Alignment.CenterEnd).padding(start = 30.dp), alpha = 0.10f)
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BbtEmblem(Modifier.size(26.dp))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(s.optString("locationName"), color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif)
                    Text("Today's seva • ${clock(start)} – ${clock(end)}", color = GoldSoft, style = MaterialTheme.typography.bodySmall)
                }
                when (phase) {
                    "on_duty", "can_close" -> Row(verticalAlignment = Alignment.CenterVertically) { PulseDot(Success, 8.dp); Text(" On duty", color = Color(0xFF7BE0A4), style = MaterialTheme.typography.labelMedium) }
                    "done" -> Text("✓ Present", color = Color(0xFF7BE0A4), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    "missed", "auto_closed" -> Text("Absent", color = Color(0xFFFF9C9C), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(12.dp))
            val deadline = instant(s, "closeDeadline")
            val (hint, hintColor) = when (phase) {
                "before" -> "Open Shift unlocks at ${clock(start)} • in ${inText((start?.toEpochMilli() ?: now) - now)}" to GoldSoft
                "can_open" -> "Open before ${clock(end)} or you'll be marked absent • ${inText((end?.toEpochMilli() ?: now) - now)} left" to Color.White
                "on_duty" -> "On duty since ${clock(inAt)} • Close Shift unlocks at ${clock(end)}" to GoldSoft
                "can_close" -> "Close by 11:59 PM, otherwise today counts as absent • ${inText((deadline?.toEpochMilli() ?: now) - now)} left" to Color.White
                "done" -> "In ${clock(inAt)} • Out ${clock(outAt)} • ${inText((outAt?.toEpochMilli() ?: 0L) - (inAt?.toEpochMilli() ?: 0L))} worked" + (if (s.optInt("extraMinutes") > 0) ", ${minutesText(s.optInt("extraMinutes"))} extra" else "") to Color(0xFF7BE0A4)
                "missed" -> "The shift was not opened before ${clock(end)}." to Color(0xFFFFC2C2)
                else -> "The shift was not closed by 11:59 PM." to Color(0xFFFFC2C2)
            }
            Text(hint, color = hintColor, style = MaterialTheme.typography.bodySmall)
            if (phase in setOf("before", "can_open", "on_duty", "can_close")) {
                ExtensionLine(session, s)
                Spacer(Modifier.height(12.dp))
                val closing = phase == "on_duty" || phase == "can_close"
                val enabled = (phase == "can_open" || phase == "can_close") && !session.busy && session.attendanceAction == null
                AttendanceButton(
                    text = if (closing) "Close Shift" else "Open Shift",
                    icon = if (closing) Icons.AutoMirrored.Filled.Logout else Icons.AutoMirrored.Filled.Login,
                    enabled = enabled
                ) {
                    if (closing) AttendanceRequests.close = s else session.attendanceAction = AttendanceAction(s, closing = false)
                }
            }
        }
    }
}

@Composable
private fun AttendanceButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp))
            .background(if (enabled) Brush.horizontalGradient(listOf(Saffron, SaffronDeep)) else Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.08f))))
            .then(if (enabled) Modifier.shine(periodMs = 3000, alpha = 0.22f) else Modifier)
            .bouncyClick(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (enabled) Icons.Filled.CameraAlt else Icons.Filled.Lock, contentDescription = null, tint = if (enabled) Color.White else GoldSoft.copy(alpha = 0.7f), modifier = Modifier.size(20.dp))
            Text("  $text", color = if (enabled) Color.White else GoldSoft.copy(alpha = 0.7f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

/** Close requests go through the host so it can check "last one out" and ask for the cash count first. */
object AttendanceRequests { var close by mutableStateOf<JSONObject?>(null) }

// ------------------------------------------------------------------ host: cash dialog + camera overlay + submit

@Composable
fun AttendanceHost(session: LiveSession, run: (suspend () -> Unit) -> Unit, sendSales: suspend () -> Unit, refreshAll: suspend () -> Unit) {
    var cashFor by remember { mutableStateOf<Pair<JSONObject, JSONObject>?>(null) }
    var submitting by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<String?>(null) }
    var cartFirst by remember { mutableStateOf<JSONObject?>(null) }

    LaunchedEffect(AttendanceRequests.close) {
        val req = AttendanceRequests.close ?: return@LaunchedEffect
        AttendanceRequests.close = null
        if (session.cart.isNotEmpty()) { cartFirst = req; return@LaunchedEffect }
        run {
            sendSales() // the cash to count includes every sale still on this phone
            refreshAttendance(session)
            val list = session.attendance?.optJSONArray("shifts")
            val s = list?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }?.firstOrNull { it.optString("shiftId") == req.optString("shiftId") } ?: req
            if (s.optBoolean("lastToClose")) {
                cashFor = s to JSONObject(request("/attendance/expected/${s.optString("shiftId")}", session.token))
            } else session.attendanceAction = AttendanceAction(s, closing = true)
        }
    }

    cartFirst?.let { req ->
        val n = session.cart.sumOf { it.quantity }
        RoyalDialog("Close shift", "Clear the cart first", { cartFirst = null }, "Clear cart & close shift", onConfirm = {
            session.clearCart(); LiveSellBridge.showCart = false
            cartFirst = null; AttendanceRequests.close = req
        }, dismiss = "Cancel") {
            Text("${if (n == 1) "1 book is" else "$n books are"} still in the cart (${formatRupees(session.cartEstimatePaise)}). The shift can be closed only when the cart is empty.", color = Navy)
            Muted("Did the customer take the books? Then finish the sale first. If not, clear the cart.")
            OutlinedButton(onClick = { cartFirst = null; session.message = ""; session.selectedTab = LiveTab.Sell; LiveSellBridge.showCart = true }, modifier = Modifier.fillMaxWidth()) { Text("Open the sale") }
        }
    }

    cashFor?.let { (s, exp) -> CashCountDialog(s, exp, onCancel = { cashFor = null }) { cash, upi ->
        cashFor = null
        session.attendanceAction = AttendanceAction(s, closing = true, countedCashPaise = cash, declaredUpiPaise = upi)
    } }

    AnimatedVisibility(
        visible = session.attendanceAction != null,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut()
    ) {
        val action = session.attendanceAction ?: return@AnimatedVisibility
        ShiftCameraScreen(
            session = session,
            action = action,
            submitting = submitting,
            onCancel = { if (!submitting) session.attendanceAction = null }
        ) { photo, fix ->
            run {
                submitting = true
                try {
                    val body = JSONObject()
                        .put("requestId", UUID.randomUUID().toString())
                        .put("shiftId", action.shift.optString("shiftId"))
                        .put("photo", photo)
                        .put("latitude", fix.latitude).put("longitude", fix.longitude)
                        .put("accuracyM", fix.accuracy.toDouble())
                        .put("mocked", isMock(fix))
                        .put("deviceTime", Instant.ofEpochMilli(System.currentTimeMillis()).toString())
                    action.countedCashPaise?.let { body.put("countedCashPaise", it) }
                    action.declaredUpiPaise?.let { body.put("declaredUpiPaise", it) }
                    val r = JSONObject(request(if (action.closing) "/attendance/checkout" else "/attendance/checkin", session.token, body))
                    session.attendanceAction = null
                    if (!action.closing) session.stallId = action.shift.optString("locationId")
                    done = when {
                        action.closing && r.optBoolean("stallClosed") -> "Shift closed. Stall closed and cash recorded. Hari Bol!"
                        action.closing -> "Shift closed. Thank you for your seva!"
                        r.optString("note").isNotBlank() && r.optString("note") != "null" -> r.optString("note")
                        else -> "Shift opened. You can start selling."
                    }
                    refreshAll()
                } finally {
                    submitting = false
                }
            }
        }
    }

    done?.let { msg ->
        LaunchedEffect(msg) { delay(2600); done = null }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SuccessBurst()
                Spacer(Modifier.height(12.dp))
                Surface(shape = RoundedCornerShape(16.dp), color = Color.White) {
                    Text(msg, color = Navy, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
                }
            }
        }
    }
}

@Composable
private fun CashCountDialog(s: JSONObject, exp: JSONObject, onCancel: () -> Unit, onConfirm: (Long, Long) -> Unit) {
    var cash by remember { mutableStateOf("") }
    var upi by remember { mutableStateOf("") }
    val cashP = rupeesToPaise(cash)?.toLong()
    val upiP = rupeesToPaise(upi)?.toLong()
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("You're the last one at ${s.optString("locationName")}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Count the cash in the box and check UPI received. Closing your shift also closes the stall.", style = MaterialTheme.typography.bodyMedium)
                Text("App expects: cash ${formatRupees(exp.optLong("expectedCashPaise"))} • UPI ${formatRupees(exp.optLong("expectedUpiPaise"))}", color = Navy, fontWeight = FontWeight.SemiBold)
                if (exp.optLong("expectedOfflinePaise") > 0) Muted("Of the UPI, ${formatRupees(exp.optLong("expectedOfflinePaise"))} came on the stall's own QR (Offline).")
                OutlinedTextField(cash, { cash = it }, label = { Text("Cash counted (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(upi, { upi = it }, label = { Text("UPI received (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
        },
        confirmButton = { TextButton(enabled = cashP != null && upiP != null, onClick = { onConfirm(cashP!!, upiP!!) }) { Text("Next: photo") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
    )
}

// ------------------------------------------------------------------ camera + GPS

@Suppress("DEPRECATION")
internal fun isMock(l: Location): Boolean = if (Build.VERSION.SDK_INT >= 31) l.isMock else l.isFromMockProvider

private fun ageMs(l: Location): Long = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000

/** True when [n] should replace [o]: real over mock, much newer, or at least as accurate. */
internal fun betterFix(n: Location, o: Location?): Boolean = when {
    o == null -> true
    isMock(o) && !isMock(n) -> true
    !isMock(o) && isMock(n) -> false
    ageMs(o) - ageMs(n) > 30_000 -> true
    else -> n.accuracy <= o.accuracy + 5f
}

internal fun locationEnabled(ctx: Context): Boolean {
    val lm = ctx.getSystemService(LocationManager::class.java) ?: return false
    return if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled
    else listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).any { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
}

/**
 * Listen to every location source the phone has (fused, GPS, mobile network / Wi-Fi) and report each fix.
 * Indoors or under a stall roof GPS alone often finds nothing; the network source answers within seconds.
 * A last-known fix under 2 minutes old is reported first so the button is usable straight away.
 * Returns a function that stops listening.
 */
@SuppressLint("MissingPermission")
internal fun startLocationWatch(ctx: Context, onFix: (Location) -> Unit): () -> Unit {
    val lm = ctx.getSystemService(LocationManager::class.java) ?: return {}
    val all = runCatching { lm.allProviders }.getOrDefault(emptyList())
    val providers = buildList {
        if (Build.VERSION.SDK_INT >= 31 && LocationManager.FUSED_PROVIDER in all) add(LocationManager.FUSED_PROVIDER)
        add(LocationManager.GPS_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
    }.filter { it in all && runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
    providers.forEach { p ->
        runCatching { lm.getLastKnownLocation(p) }.getOrNull()?.takeIf { ageMs(it) < 120_000 }?.let(onFix)
    }
    val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) = onFix(l)
        @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }
    providers.forEach { p -> runCatching { lm.requestLocationUpdates(p, 1000L, 0f, listener, Looper.getMainLooper()) } }
    return { runCatching { lm.removeUpdates(listener) } }
}

/** One good fix for pinning a stall: waits up to 20 s for ±30 m or better, else returns the best seen. */
internal suspend fun currentFix(ctx: Context): Location? {
    var best: Location? = null
    val stop = withContext(Dispatchers.Main) { startLocationWatch(ctx) { l -> if (betterFix(l, best)) best = l } }
    try {
        withTimeoutOrNull(20_000) {
            while (true) {
                val b = best
                if (b != null && !isMock(b) && b.accuracy <= 30f) break
                delay(500)
            }
        }
    } finally {
        withContext(Dispatchers.Main) { stop() }
    }
    return best
}

private fun processPhoto(proxy: ImageProxy, stampLines: List<String>): Bitmap {
    val raw = proxy.toBitmap()
    val rot = proxy.imageInfo.rotationDegrees
    proxy.close()
    val m = Matrix().apply { postRotate(rot.toFloat()) }
    val scale = 1280f / maxOf(raw.width, raw.height)
    if (scale < 1f) m.postScale(scale, scale)
    val bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).copy(Bitmap.Config.ARGB_8888, true)
    val c = android.graphics.Canvas(bmp)
    val ts = bmp.width * 0.034f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = ts; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.RIGHT
        setShadowLayer(3f, 0f, 0f, android.graphics.Color.BLACK)
    }
    val pad = ts * 0.6f
    val lineH = ts * 1.32f
    val w = stampLines.maxOf { paint.measureText(it) } + pad * 2
    val h = lineH * stampLines.size + pad
    val right = bmp.width - pad
    val bottom = bmp.height - pad
    c.drawRoundRect(RectF(right - w, bottom - h, right, bottom), ts * 0.5f, ts * 0.5f, Paint().apply { color = android.graphics.Color.argb(160, 10, 20, 50) })
    stampLines.forEachIndexed { i, l ->
        paint.color = if (i == 0) android.graphics.Color.rgb(233, 190, 94) else android.graphics.Color.WHITE
        c.drawText(l, right - pad, bottom - h + pad / 2 + lineH * (i + 1) - ts * 0.3f, paint)
    }
    return bmp
}

private fun toBase64(b: Bitmap): String {
    var q = 75
    var bytes: ByteArray
    do {
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, q, out)
        bytes = out.toByteArray()
        q -= 15
    } while (bytes.size > 1_200_000 && q > 30)
    return Base64.encodeToString(bytes, Base64.NO_WRAP)
}

@Composable
private fun ShiftCameraScreen(
    session: LiveSession,
    action: AttendanceAction,
    submitting: Boolean,
    onCancel: () -> Unit,
    onSubmit: (String, Location) -> Unit
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    // The phone's keyboard would lie over the camera button (after the cash count it comes back for the search box).
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { repeat(4) { focus.clearFocus(force = true); keyboard?.hide(); delay(300) } }
    fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var camOk by remember { mutableStateOf(has(Manifest.permission.CAMERA)) }
    var gpsOk by remember { mutableStateOf(has(Manifest.permission.ACCESS_FINE_LOCATION) || has(Manifest.permission.ACCESS_COARSE_LOCATION)) }
    var precise by remember { mutableStateOf(has(Manifest.permission.ACCESS_FINE_LOCATION)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        camOk = r[Manifest.permission.CAMERA] ?: camOk
        precise = r[Manifest.permission.ACCESS_FINE_LOCATION] ?: precise
        gpsOk = precise || (r[Manifest.permission.ACCESS_COARSE_LOCATION] ?: gpsOk)
    }
    LaunchedEffect(Unit) { if (!camOk || !gpsOk) launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
    androidx.activity.compose.BackHandler(onBack = onCancel)

    var fix by remember { mutableStateOf<Location?>(null) }
    var gpsTry by remember { mutableIntStateOf(0) }
    var searchingLong by remember { mutableStateOf(false) }
    var locOn by remember { mutableStateOf(locationEnabled(context)) }
    // Re-check "Location" after the user comes back from Settings.
    LaunchedEffect(gpsTry) { while (true) { locOn = locationEnabled(context); delay(2000) } }
    DisposableEffect(gpsOk, locOn, gpsTry) {
        val stop = if (gpsOk && locOn) startLocationWatch(context) { l -> if (betterFix(l, fix)) fix = l } else ({})
        onDispose { stop() }
    }
    LaunchedEffect(gpsOk, locOn, gpsTry) { searchingLong = false; delay(20_000); searchingLong = fix == null }
    val gpsState = when {
        !gpsOk -> "Allow location to continue"
        !locOn -> "Location is off. Tap to turn it on."
        fix == null && searchingLong -> "Still searching… step out from under the roof, or tap to retry"
        fix == null -> "Getting your location…"
        isMock(fix!!) -> "Fake GPS detected. Turn off mock location apps."
        !precise && fix!!.accuracy > 200f -> "Approximate only (±${fix!!.accuracy.toInt()} m). Tap and allow Precise location."
        else -> "Location ±${fix!!.accuracy.toInt()} m"
    }
    fun fixLocation() {
        when {
            !gpsOk || (!precise && (fix?.accuracy ?: 999f) > 200f) -> launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            !locOn -> runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            else -> { fix = null; gpsTry++ }
        }
    }

    var front by remember { mutableStateOf(true) }
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    LaunchedEffect(camOk) {
        if (!camOk) return@LaunchedEffect
        val f = ProcessCameraProvider.getInstance(context)
        f.addListener({ provider = f.get() }, ContextCompat.getMainExecutor(context))
    }
    LaunchedEffect(provider, front, shot) {
        val p = provider ?: return@LaunchedEffect
        p.unbindAll()
        if (shot != null) return@LaunchedEffect
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
        val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        runCatching { p.bindToLifecycle(owner, selector, preview, capture) }.onFailure {
            if (front) front = false else error = "Camera not available"
        }
    }
    DisposableEffect(Unit) { onDispose { provider?.unbindAll() } }

    val stall = action.shift.optString("locationName")
    val title = if (action.closing) "Close Shift" else "Open Shift"
    val usable = fix != null && !isMock(fix!!) && (precise || fix!!.accuracy <= 200f)

    fun takePhoto() {
        val l = fix ?: return
        capturing = true
        val time = Instant.ofEpochMilli(serverNow(session)).atZone(IST).format(DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm:ss a"))
        val lines = listOf(time, "${title.uppercase()} • $stall", "%.5f, %.5f ±%dm".format(l.latitude, l.longitude, l.accuracy.toInt()), session.displayName.ifBlank { session.username })
        capture.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                scope.launch {
                    shot = withContext(Dispatchers.Default) { processPhoto(image, lines) }
                    capturing = false
                }
            }
            override fun onError(exception: ImageCaptureException) { capturing = false; error = "Could not take photo: ${exception.message}" }
        })
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val current = shot
        if (current == null) {
            if (camOk) AndroidView({ previewView }, Modifier.fillMaxSize())
            else Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Camera permission is needed to open or close your shift.", color = Color.White)
                TextButton(onClick = { launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION)) }) { Text("Allow", color = GoldSoft) }
            }
        } else Image(current.asImageBitmap(), contentDescription = "Captured photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())

        // Top: title, stall, GPS state
        Column(Modifier.fillMaxWidth().statusBarsPadding().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent))).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif)
                    Text(if (shot == null) "Take a selfie with $stall behind you" else "Check the photo, then submit", color = GoldSoft, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = onCancel, enabled = !submitting) { Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = Color.White) }
            }
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(50), color = if (usable) Success.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.18f),
                modifier = Modifier.bouncyClick(enabled = !usable || searchingLong) { fixLocation() }
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.LocationOn, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Text(" $gpsState", color = Color.White, style = MaterialTheme.typography.labelMedium)
                    if (gpsOk && locOn && fix == null && !searchingLong) { Spacer(Modifier.width(8.dp)); CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp) }
                    else if (!usable) { Spacer(Modifier.width(6.dp)); Icon(Icons.Filled.Refresh, contentDescription = "Fix location", tint = Color.White, modifier = Modifier.size(18.dp)) }
                }
            }
            if (error.isNotEmpty()) Text(error, color = Color(0xFFFF9C9C), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            if (session.message.isNotEmpty() && submitting.not() && shot != null) Text(session.message, color = Color(0xFFFF9C9C), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }

        // Bottom controls
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                .padding(horizontal = 24.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
        ) {
            AnimatedContent(shot == null, label = "camControls") { live ->
                if (live) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(onClick = { front = !front }) { Icon(Icons.Filled.Cameraswitch, contentDescription = "Switch camera", tint = Color.White, modifier = Modifier.size(30.dp)) }
                    Box(
                        Modifier.size(78.dp).clip(CircleShape).border(4.dp, if (usable) Gold else Color.Gray, CircleShape).padding(8.dp).clip(CircleShape)
                            .background(if (usable && !capturing) Color.White else Color.Gray)
                            .bouncyClick(enabled = usable && !capturing && camOk) { takePhoto() },
                        contentAlignment = Alignment.Center
                    ) { if (capturing) CircularProgressIndicator(Modifier.size(28.dp), color = Navy) else Icon(Icons.Filled.CameraAlt, contentDescription = "Take photo", tint = Navy) }
                    Spacer(Modifier.size(48.dp))
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = RoundedCornerShape(16.dp), color = Color.White.copy(alpha = 0.15f), modifier = Modifier.weight(1f).height(54.dp).bouncyClick(enabled = !submitting) { shot = null }) {
                        Box(contentAlignment = Alignment.Center) { Text("Retake", color = Color.White, fontWeight = FontWeight.SemiBold) }
                    }
                    Box(
                        Modifier.weight(2f).height(54.dp).clip(RoundedCornerShape(16.dp))
                            .background(Brush.horizontalGradient(listOf(Saffron, SaffronDeep)))
                            .bouncyClick(enabled = !submitting && usable) {
                                val b = shot ?: return@bouncyClick
                                val l = fix ?: return@bouncyClick
                                scope.launch { onSubmit(withContext(Dispatchers.Default) { toBase64(b) }, l) }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (submitting) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White)
                        else Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color.White)
                            Text("  Submit • $title", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
