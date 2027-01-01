package com.iskcon.bbt.ui.screens.live

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Ink
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject

/*
 * The shift on the Sell page. In a shift: the books, and when its time is over a sheet asks to close it.
 * Out of a shift: no search, no scan button, only what is going on and what to do next.
 */

private const val REMIND_MS = 30 * 60_000L

/** My shift that matters now, and whether its time (with approved extra time) is over. */
internal data class SellShift(val shift: JSONObject, val phase: String, val closeDue: Boolean, val remind: Boolean) {
    val id: String get() = shift.optString("shiftId")
    val stall: String get() = shift.optString("locationName")
    val hours: String get() = "${clockText(shift.optString("startsAt"))} – ${clockText(shift.optString("endsAt"))}"
}

/** "Later" answers; they outlive a change of tab, not a restart of the app. */
internal object ShiftPrompts {
    val openLater = mutableStateMapOf<String, Boolean>()
    /** Shift -> when to ask again (server time). */
    val closeLater = mutableStateMapOf<String, Long>()
}

private fun millis(s: JSONObject, key: String): Long? = runCatching { java.time.Instant.parse(s.optString(key)).toEpochMilli() }.getOrNull()

/** One shift of today: first the one to close or work on, then the one to open, the next one, and last what is over. */
internal fun sellShift(session: LiveSession, now: Long): SellShift? {
    val list = session.attendance?.optJSONArray("shifts") ?: return null
    val today = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.filter { (millis(it, "closeDeadline") ?: Long.MAX_VALUE) > now }
    val withPhase = today.map { it to attendancePhase(it, now) }
    val (s, phase) = listOf("can_close", "on_duty", "can_open", "before").firstNotNullOfOrNull { p -> withPhase.firstOrNull { it.second == p } } ?: withPhase.lastOrNull() ?: return null
    val due = phase == "can_close" && now >= (millis(s, "endsAt") ?: Long.MAX_VALUE) + s.optInt("approvedMinutes") * 60_000L
    return SellShift(s, phase, due, due && now >= (ShiftPrompts.closeLater[s.optString("shiftId")] ?: 0))
}

/** Follows the clock every second, but the page is drawn again only when something really changes. */
@Composable
internal fun rememberSellShift(session: LiveSession): SellShift? {
    var state by remember { mutableStateOf(sellShift(session, serverNow(session))) }
    LaunchedEffect(session.attendance, session.serverOffsetMs) {
        while (true) {
            val now = serverNow(session)
            state = sellShift(session, now)
            session.shiftDayOver = session.myOpenShift?.let { (millis(it, "closeDeadline") ?: Long.MAX_VALUE) <= now } ?: false
            delay(1000)
        }
    }
    return state
}

/**
 * A new allocation, more time from the admin, or the previous shift being closed shows up by itself:
 * asked every minute out of a shift, every five minutes while selling, and whenever the app comes back to the front.
 */
@Composable
internal fun ShiftWatch(session: LiveSession, selling: Boolean, refreshAll: suspend () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val quiet by rememberUpdatedState(session.cart.isEmpty() && !LiveSellBridge.paying && session.attendanceAction == null)
    LaunchedEffect(session.token, selling) {
        fun print() = session.attendance?.optJSONArray("shifts")?.toString()
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (session.token.isNotEmpty()) {
                if (quiet && !session.busy) try {
                    val before = print()
                    refreshAttendance(session)
                    if (before != print()) refreshAll()
                } catch (e: CancellationException) { throw e } catch (_: Exception) { } // asked again soon
                delay(if (selling) 300_000 else 60_000)
            }
        }
    }
}

// ---------------------------------------------------------------- out of a shift

private class Notice(val icon: ImageVector, val color: Color, val title: String, val text: String)

private fun notice(session: LiveSession, s: SellShift?, reason: String, now: Long): Notice {
    val calendar = Icons.Filled.DateRange
    if (s == null) return if (session.attendance == null) Notice(Icons.Filled.Lock, Navy, reason, "Connect to the internet to see your shift.")
    else Notice(calendar, Navy, "No shift allocated to you today", "You can sell only during your shift. If you should be working today, ask the stall manager.")
    val end = clockText(s.shift.optString("endsAt"))
    return when (s.phase) {
        "before" -> Notice(calendar, Navy, "Your shift starts at ${clockText(s.shift.optString("startsAt"))}", "You can open it in ${inText((millis(s.shift, "startsAt") ?: now) - now)}. Selling starts after that.")
        "can_open" -> Notice(Icons.AutoMirrored.Filled.Login, SaffronDeep, "Open your shift to start selling", "Open it before $end, or today counts as absent.")
        "missed" -> Notice(Icons.Filled.Error, Danger, "This shift was not opened", "It ended at $end, so today counts as absent. If this is wrong, tell the admin.")
        "done" -> Notice(Icons.Filled.CheckCircle, Success, "Your shift is closed", "You worked from ${clockText(s.shift.optString("checkinAt"))} to ${clockText(s.shift.optString("checkoutAt"))}. You can sell again in your next shift. Thank you for your seva!")
        "auto_closed" -> Notice(Icons.Filled.Error, Danger, "This shift was not closed", "Today counts as absent. If this is wrong, tell the admin.")
        else -> when {
            s.shift.optString("locationId") != session.stallId -> Notice(Icons.Filled.Lock, Navy, "Your shift is at ${s.stall}", "You have opened it there.")
            s.shift.optString("shiftStatus") == "scheduled" -> Notice(calendar, Navy, "The shift before yours is still open", "You have opened your shift. Selling starts here by itself when the earlier shift at ${s.stall} is closed.")
            else -> Notice(Icons.Filled.Lock, Navy, reason, "")
        }
    }
}

/** The whole Sell page while this person cannot sell. */
@Composable
internal fun OutOfShift(session: LiveSession, s: SellShift?, reason: String, onSelectStall: (String) -> Unit, onRefresh: () -> Unit) {
    var now by remember { mutableLongStateOf(serverNow(session)) }
    LaunchedEffect(session.serverOffsetMs) { while (true) { now = serverNow(session); delay(5000) } }
    val n = notice(session, s, reason, now)
    val unsent = OfflineStore.unsent(session).size
    Column(Modifier.fillMaxSize()) {
        Text(
            "Hare Krishna, ${session.displayName.ifBlank { session.username }.trim()} 🙏", color = Color.White, fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif,
            modifier = Modifier.fillMaxWidth().background(Navy).padding(horizontal = 16.dp, vertical = 15.dp)
        )
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(84.dp).background(n.color.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) { Icon(n.icon, contentDescription = null, tint = n.color, modifier = Modifier.size(42.dp)) }
                Spacer(Modifier.height(20.dp))
                Text(n.title, color = Ink, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                if (s != null) Text("${s.stall}, ${s.hours}", color = Navy, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                if (n.text.isNotEmpty()) Text(n.text, color = Ink.copy(alpha = 0.72f), fontSize = 16.sp, lineHeight = 23.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                if (unsent > 0) Text("$unsent ${if (unsent == 1) "sale is" else "sales are"} still on this phone. Keep the app open with internet.", color = Danger, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
                Spacer(Modifier.height(24.dp))
                val elsewhere = s != null && s.phase in setOf("on_duty", "can_close") && s.shift.optString("locationId") != session.stallId
                when {
                    s?.phase == "can_open" -> BigButton("Open Now", solid = true, enabled = !session.busy && session.attendanceAction == null) { session.attendanceAction = AttendanceAction(s.shift, closing = false) }
                    elsewhere -> BigButton("Go to ${s!!.stall}", solid = true, enabled = !session.busy) { onSelectStall(s.shift.optString("locationId")) }
                    else -> BigButton("Check again", solid = false, enabled = !session.busy, onClick = onRefresh)
                }
                if (s == null && session.attendance == null) Box(Modifier.padding(top = 16.dp)) { StallPicker(session, onSelectStall) }
            }
        }
    }
}

@Composable
private fun BigButton(text: String, solid: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val dim = if (enabled) 1f else 0.45f
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        color = if (solid) SaffronDeep.copy(alpha = dim) else Color.White, border = if (solid) null else BorderStroke(1.2.dp, Navy.copy(alpha = dim))
    ) { Box(contentAlignment = Alignment.Center) { Text(text, color = if (solid) Color.White else Navy.copy(alpha = dim), fontSize = 18.sp, fontWeight = FontWeight.Bold) } }
}

// ---------------------------------------------------------------- the sheets

/** A question from the bottom of the page. Only its two buttons (or Back, the same as later) answer it. */
@Composable
private fun ShiftSheet(open: Boolean, icon: ImageVector, title: String, s: SellShift?, text: String, now: String, later: String, busy: Boolean, onNow: () -> Unit, onLater: () -> Unit, more: @Composable () -> Unit = {}) {
    BackHandler(enabled = open) { onLater() }
    // It comes where the books and Cash are: a finger already on its way must not answer it.
    var ready by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    LaunchedEffect(open) { ready = false; if (open) { focus.clearFocus(); delay(700); ready = true } } // the phone's keyboard goes away too
    AnimatedVisibility(open, enter = fadeIn(tween(200)), exit = fadeOut(tween(150))) {
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(remember { MutableInteractionSource() }, null) { })
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(open, enter = slideInVertically(tween(260)) { it }, exit = slideOutVertically(tween(180)) { it }) {
            Surface(color = Color.White, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(52.dp).background(SaffronDeep.copy(alpha = 0.13f), CircleShape), contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, tint = SaffronDeep, modifier = Modifier.size(27.dp)) }
                        Column(Modifier.weight(1f)) {
                            Text(title, color = Ink, fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
                            if (s != null) Text("${s.stall}, ${s.hours}", color = Navy, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(text, color = Ink.copy(alpha = 0.75f), fontSize = 15.sp, lineHeight = 21.sp)
                    BigButton(now, solid = true, enabled = !busy) { if (ready) onNow() }
                    BigButton(later, solid = false) { if (ready) onLater() }
                    more()
                }
            }
        }
    }
}

@Composable
internal fun OpenShiftSheet(session: LiveSession, s: SellShift?) {
    val open = s?.phase == "can_open" && ShiftPrompts.openLater[s.id] != true && session.attendanceAction == null
    ShiftSheet(
        open, Icons.AutoMirrored.Filled.Login, "Open your shift", s, "Take your photo at the stall, then start selling. Open it before ${clockText(s?.shift?.optString("endsAt").orEmpty())}, or today counts as absent.",
        "Open Now", "Open Later", session.busy,
        onNow = { s?.let { session.attendanceAction = AttendanceAction(it.shift, closing = false) } },
        onLater = { s?.let { ShiftPrompts.openLater[it.id] = true } }
    )
}

/** [quiet]: no books in the sale, nothing to undo, no search. A customer is never interrupted. */
@Composable
internal fun CloseShiftSheet(session: LiveSession, s: SellShift?, quiet: Boolean) {
    var asking by remember { mutableStateOf(false) }
    fun later() { s?.let { ShiftPrompts.closeLater[it.id] = serverNow(session) + REMIND_MS } }
    ShiftSheet(
        s?.remind == true && quiet && session.attendanceAction == null, Icons.AutoMirrored.Filled.Logout, "Your shift time is over", s,
        "Close it before 11:59 PM, or today counts as absent. With Close Later you can go on selling; you are asked again in 30 minutes.",
        "Close Now", "Close Later", session.busy,
        onNow = { later(); s?.let { AttendanceRequests.close = it.shift } },
        onLater = { later() },
        more = { if (s?.shift?.optJSONObject("extension")?.optString("status") != "pending") TextButton(enabled = !session.busy, onClick = { asking = true }, modifier = Modifier.fillMaxWidth()) { Text("Ask the admin for more time", color = Navy, fontWeight = FontWeight.Bold) } }
    )
    if (asking && s != null) AskDialog(session, s.shift) { asking = false; later() }
}

/** After "Close Later": a thin line that keeps the button within reach. */
@Composable
internal fun CloseShiftLine(session: LiveSession, s: SellShift?) {
    if (s?.closeDue != true || ShiftPrompts.closeLater[s.id] == null) return
    Row(Modifier.fillMaxWidth().background(Color(0xFFFFF1DC)).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Shift time ended at ${clockText(s.shift.optString("endsAt"))}", color = Ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
        TextButton(enabled = !session.busy && session.attendanceAction == null, onClick = { AttendanceRequests.close = s.shift }) { Text("Close shift", color = SaffronDeep, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
    }
}
