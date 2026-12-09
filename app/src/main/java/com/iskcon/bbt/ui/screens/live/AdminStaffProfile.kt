package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

/*
 * Staff Directory (admin): a royal list of everyone who works with us, and a read-only profile per person
 * with attendance, stalls worked, sales, incentives and a performance graph. Shifts are assigned only in
 * Allocate; here the admin edits personal details and activates / deactivates.
 */

private val Line = Color(0xFFEDE3CF)

@Composable
internal fun StaffDirectoryList(
    session: LiveSession,
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    onRefresh: () -> Unit,
    footer: @Composable () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) } // 0 Active, 1 Sellers, 2 Managers, 3 Inactive, 4 All
    val people = session.staff.filter { it.optString("role") != "super_admin" }
    fun matches(w: JSONObject) = query.isBlank() ||
        listOf("full_name", "display_name", "username", "mobile", "employee_code").any { w.optString(it).contains(query.trim(), ignoreCase = true) }
    val active = people.filter { it.optBoolean("active", true) }
    val shown = when (filter) {
        0 -> active
        1 -> active.filter { it.optString("role") == "seller" }
        2 -> active.filter { it.optString("role") in setOf("stall_manager", "godown_manager") }
        3 -> people.filter { !it.optBoolean("active", true) }
        else -> people
    }.filter(::matches).sortedBy { staffLabel(it).lowercase() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp))
                .background(Brush.verticalGradient(listOf(NavyDeep, Navy)))
        ) {
            RotatingMandala(Modifier.size(170.dp).align(Alignment.CenterEnd).padding(start = 40.dp), alpha = 0.10f)
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Our Sevaks", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif)
                        Text("Profiles, attendance and performance", color = GoldSoft, style = MaterialTheme.typography.bodySmall)
                    }
                    Surface(
                        shape = RoundedCornerShape(50), color = Gold,
                        modifier = Modifier.bouncyClick(enabled = !session.busy, onClick = onCreate)
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Add, contentDescription = null, tint = NavyDeep, modifier = Modifier.size(18.dp))
                            Text(" Add", color = NavyDeep, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HeroStat("${active.size}", "Active", Modifier.weight(1f))
                    HeroStat("${active.count { it.optString("role") == "seller" }}", "Sellers", Modifier.weight(1f))
                    HeroStat("${people.size - active.size}", "Inactive", Modifier.weight(1f))
                }
            }
        }
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CompactSearch(query, "Search name, mobile, code") { query = it }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Active", "Sellers", "Managers", "Inactive", "All").forEachIndexed { i, l -> AdminChip(l, filter == i) { filter = i } }
            }
            if (shown.isEmpty()) Text(if (people.isEmpty()) "No staff yet. Tap Add to create someone." else "No one matches", color = Muted2, modifier = Modifier.padding(8.dp))
            shown.forEachIndexed { i, w -> DirectoryCard(w, Modifier.staggerIn(i.coerceAtMost(12), 35)) { onOpen(w.optString("id")) } }
            footer()
            TextButton(onClick = onRefresh) {
                Icon(Icons.Filled.Refresh, contentDescription = null, tint = Navy, modifier = Modifier.size(18.dp))
                Text(" Refresh", color = Navy)
            }
        }
    }
}

@Composable
private fun HeroStat(value: String, label: String, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = Color.White.copy(alpha = 0.10f), border = BorderStroke(0.8.dp, Gold.copy(alpha = 0.35f))) {
        Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = Gold, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun DirectoryCard(w: JSONObject, modifier: Modifier, onClick: () -> Unit) {
    val name = staffLabel(w)
    val active = w.optBoolean("active", true)
    val stalls = w.optJSONArray("location_names").toStringList()
    Surface(
        shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth().graphicsLayer { alpha = if (active) 1f else 0.6f }.bouncyClick(onClick = onClick)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(name, 48.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, color = Navy, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (!active) { Spacer(Modifier.width(6.dp)); RoyalTag("Inactive", Danger) }
                }
                Text(
                    listOf(roleLabel(w.optString("role")), w.optString("employee_code").takeIf { it.isNotBlank() && it != "null" }, w.optString("mobile").takeIf { it.isNotBlank() && it != "null" })
                        .filterNotNull().joinToString(" • "),
                    color = Muted2, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (stalls.isNotEmpty()) Text("🏪 " + stalls.joinToString(", "), color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Gold)
        }
    }
}

/** One person's profile: hero, range switch, KPIs, sales graph, attendance dots, stalls, shifts, personal details. */
@Composable
internal fun StaffProfileScreen(
    session: LiveSession,
    staffId: String,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onEdit: () -> Unit,
    onBack: () -> Unit
) {
    val member = session.staff.firstOrNull { it.optString("id") == staffId }
    var days by remember { mutableIntStateOf(30) }
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(staffId, days, reload) {
        error = ""
        runCatching { JSONObject(request("/staff/$staffId/history?days=$days", session.token)) }
            .onSuccess { data = it }
            .onFailure { error = it.message ?: "Could not load history" }
    }
    androidx.activity.compose.BackHandler(onBack = onBack)

    val name = member?.let(::staffLabel) ?: data?.optJSONObject("staff")?.optString("name").orEmpty()
    val active = member?.optBoolean("active", true) ?: true

    Column(Modifier.fillMaxSize().background(Ivory).verticalScroll(rememberScrollState())) {
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                .background(Brush.verticalGradient(listOf(NavyDeep, Navy)))
        ) {
            RotatingMandala(Modifier.size(200.dp).align(Alignment.TopEnd).padding(start = 60.dp), alpha = 0.10f)
            Column(Modifier.padding(bottom = 18.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) }
                    Text("Staff profile", color = GoldSoft, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    if (member != null) Surface(shape = RoundedCornerShape(50), color = Gold, modifier = Modifier.bouncyClick(onClick = onEdit)) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Edit, contentDescription = null, tint = NavyDeep, modifier = Modifier.size(16.dp))
                            Text(" Edit details", color = NavyDeep, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Row(Modifier.padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(name.ifBlank { "?" }, 68.dp)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(name, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(roleLabel(member?.optString("role").orEmpty()), member?.optString("employee_code")?.takeIf { it.isNotBlank() && it != "null" }).filterNotNull().joinToString(" • "),
                            color = GoldSoft, style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (active) { PulseDot(Success, 7.dp); Text(" Active", color = Color(0xFF7BE0A4), style = MaterialTheme.typography.labelMedium) }
                            else Text("Inactive", color = Color(0xFFFF9C9C), style = MaterialTheme.typography.labelMedium)
                            val mobile = member?.optString("mobile").orEmpty()
                            if (mobile.isNotBlank() && mobile != "null") {
                                Spacer(Modifier.width(12.dp))
                                Icon(Icons.Filled.Phone, contentDescription = null, tint = GoldSoft, modifier = Modifier.size(14.dp))
                                Text(" $mobile", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                Row(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7 to "7 days", 30 to "30 days", 90 to "90 days").forEach { (d, l) -> RangePill(l, days == d) { days = d } }
                }
            }
        }

        if (error.isNotEmpty() && data == null) {
            Column(Modifier.padding(20.dp)) {
                Text(error, color = Danger)
                TextButton(onClick = { reload++ }) { Text("Try again") }
            }
        }
        val d = data
        if (d == null && error.isEmpty()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) { Box(Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(18.dp)).shimmer()) }
            }
        }
        if (d != null) AnimatedContent(d, transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(150)) }, label = "profile") { h ->
            ProfileBody(h, days, member)
        }
        StaffPayCard(session, staffId, run, submit)

        if (member != null) Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            val isSelf = staffId == session.actorId
            TextButton(
                enabled = !session.busy && session.pending.isEmpty() && !isSelf,
                onClick = {
                    run {
                        submit("/staff/active", JSONObject().put("requestId", UUID.randomUUID().toString()).put("staffId", staffId).put("active", !active))
                        session.message = if (active) "Deactivated $name" else "Activated $name"
                        refreshAll()
                    }
                }
            ) { Text(if (active) "Deactivate $name" else "Activate $name", color = if (active) Danger else Success) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun RangePill(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50), color = if (selected) Gold else Color.White.copy(alpha = 0.10f),
        border = if (selected) null else BorderStroke(0.8.dp, Gold.copy(alpha = 0.4f)),
        modifier = Modifier.bouncyClick(onClick = onClick)
    ) {
        Text(text, color = if (selected) NavyDeep else Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
    }
}

@Composable
private fun ProfileBody(h: JSONObject, days: Int, member: JSONObject?) {
    val att = h.optJSONObject("attendance") ?: JSONObject()
    val inc = h.optJSONObject("incentives") ?: JSONObject()
    val sales = h.optJSONObject("sales") ?: JSONObject()
    val daily = h.optJSONArray("daily").objects()
    val pct = if (att.isNull("attendancePct")) null else att.optDouble("attendancePct")

    Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Kpi(Icons.Filled.CalendarMonth, Color(0xFFFFF3DC), Saffron, "Days worked", Modifier.weight(1f).staggerIn(0)) {
                AnimatedCount(att.optLong("daysWorked"), MaterialTheme.typography.headlineSmall, Navy)
                Text("${att.optInt("shiftsAttended")} shifts", color = Muted2, style = MaterialTheme.typography.labelSmall)
            }
            Kpi(Icons.Filled.EventAvailable, Color(0xFFE6F6EC), Success, "Attendance", Modifier.weight(1f).staggerIn(1)) {
                Text(pct?.let { "${it.toInt()}%" } ?: "—", color = Navy, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("${att.optInt("shiftsNotOpened")} not opened • ${att.optInt("upcomingShifts")} upcoming", color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Kpi(Icons.Filled.MenuBook, Color(0xFFEDEBFF), Color(0xFF6B5FD3), "Own sales (all time)", Modifier.weight(1f).staggerIn(2)) {
                AnimatedRupees(sales.optLong("netPaise"), MaterialTheme.typography.titleLarge, Navy, fontWeight = FontWeight.Bold)
                Text("${sales.optInt("count")} bills • ${sales.optLong("books")} books", color = Muted2, style = MaterialTheme.typography.labelSmall)
            }
            Kpi(Icons.Filled.CurrencyRupee, Color(0xFFFFF3DC), Gold, "Sales credit (all time)", Modifier.weight(1f).staggerIn(3)) {
                AnimatedRupees(inc.optLong("salesCreditPaise"), MaterialTheme.typography.titleLarge, Navy, fontWeight = FontWeight.Bold)
                Text("Shift sales ÷ 2 when present", color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        ProfileCard("Performance • last $days days") {
            val total = daily.sumOf { it.optLong("salesPaise") }
            val workedDays = daily.count { it.optInt("shifts") > 0 }
            Row(verticalAlignment = Alignment.Bottom) {
                AnimatedRupees(total, MaterialTheme.typography.titleLarge, Navy, fontWeight = FontWeight.Bold)
                Text("  sold • on duty $workedDays of ${daily.size} days", color = Muted2, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(10.dp))
            SalesBars(daily, Modifier.fillMaxWidth().height(130.dp))
            Spacer(Modifier.height(6.dp))
            Row {
                Text(shortDay(daily.firstOrNull()?.optString("day")), color = Muted2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Text(shortDay(daily.lastOrNull()?.optString("day")), color = Muted2, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(12.dp))
            Text("Attendance", color = Navy, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            AttendanceDots(daily)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(Success)); Text(" On duty   ", color = Muted2, style = MaterialTheme.typography.labelSmall)
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(Line)); Text(" Off", color = Muted2, style = MaterialTheme.typography.labelSmall)
            }
        }

        val stalls = h.optJSONArray("stalls").objects()
        ProfileCard("Stalls worked") {
            if (stalls.isEmpty()) Text("No shifts worked yet", color = Muted2)
            val max = stalls.maxOfOrNull { it.optInt("shifts") }?.coerceAtLeast(1) ?: 1
            stalls.forEachIndexed { i, s ->
                if (i > 0) Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Storefront, contentDescription = null, tint = Saffron, modifier = Modifier.size(18.dp))
                    Text(" " + s.optString("name"), color = Navy, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${s.optInt("shifts")} shifts • last ${shortDay(s.optString("lastDay"))}", color = Muted2, style = MaterialTheme.typography.labelSmall)
                }
                GrowBar(s.optInt("shifts").toFloat() / max, Modifier.padding(top = 4.dp))
            }
        }

        val upcoming = h.optJSONArray("upcoming").objects()
        if (upcoming.isNotEmpty()) ProfileCard("Coming up") { upcoming.forEach { ShiftLine(it) } }
        ProfileCard("Recent shifts") {
            val recent = h.optJSONArray("recentShifts").objects().filter { it.optString("status") != "scheduled" || isPast(it) }
            if (recent.isEmpty()) Text("No shifts yet", color = Muted2)
            recent.take(15).forEach { ShiftLine(it) }
        }

        if (member != null) PersonalDetails(member)
    }
}

@Composable
private fun Kpi(icon: ImageVector, bg: Color, tint: Color, label: String, modifier: Modifier, body: @Composable () -> Unit) {
    Surface(modifier, shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 2.dp) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(bg), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                }
                Text(" $label", color = Muted2, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
            body()
        }
    }
}

@Composable
private fun ProfileCard(title: String, body: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = Color.White, shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth().staggerIn(4)) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = Navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Serif)
            Box(Modifier.padding(vertical = 8.dp).width(36.dp).height(2.dp).background(Gold))
            body()
        }
    }
}

/** Daily sales bars that grow in; days on duty get a gold bar, other days a faint stub. */
@Composable
private fun SalesBars(daily: List<JSONObject>, modifier: Modifier) {
    val grow = remember(daily) { Animatable(0f) }
    LaunchedEffect(daily) { grow.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    val max = (daily.maxOfOrNull { it.optLong("salesPaise") } ?: 0L).coerceAtLeast(1L)
    Canvas(modifier) {
        if (daily.isEmpty()) return@Canvas
        val slot = size.width / daily.size
        val bw = (slot * 0.62f).coerceAtLeast(2f)
        daily.forEachIndexed { i, d ->
            val v = d.optLong("salesPaise")
            val onDuty = d.optInt("shifts") > 0
            val hgt = if (v > 0) (size.height * 0.92f * v / max) * grow.value else 4f
            val x = i * slot + (slot - bw) / 2
            drawRoundRect(
                brush = if (v > 0) Brush.verticalGradient(listOf(Color(0xFFFFD976), Saffron)) else Brush.verticalGradient(listOf(if (onDuty) GoldSoft else Line, if (onDuty) GoldSoft else Line)),
                topLeft = Offset(x, size.height - hgt),
                size = Size(bw, hgt),
                cornerRadius = CornerRadius(bw / 2, bw / 2)
            )
        }
    }
}

@Composable
private fun AttendanceDots(daily: List<JSONObject>) {
    val perRow = if (daily.size <= 31) daily.size.coerceAtLeast(1) else 30
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        daily.chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                row.forEach { d ->
                    Box(Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(3.dp)).background(if (d.optInt("shifts") > 0) Success else Line))
                }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun GrowBar(fraction: Float, modifier: Modifier) {
    val grow = remember(fraction) { Animatable(0f) }
    LaunchedEffect(fraction) { grow.animateTo(fraction, tween(600, easing = FastOutSlowInEasing)) }
    Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(Line)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(grow.value).clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Gold, Saffron))))
    }
}

@Composable
private fun ShiftLine(s: JSONObject) {
    val status = s.optString("status")
    val (label, color) = when {
        s.optBoolean("attended") && status == "open" -> "On duty now" to Success
        s.optBoolean("attended") -> "Attended" to Success
        isPast(s) -> "Not opened" to Danger
        else -> "Upcoming" to Navy
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text("${shortDay(s.optString("day"))} • ${istTimeRange(s)}", color = Navy, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(s.optString("locationName"), color = Muted2, style = MaterialTheme.typography.labelSmall)
        }
        if (!s.isNull("incentivePaise")) Text(formatRupees(s.optLong("incentivePaise")) + if (s.optBoolean("approved")) " ✓" else "", color = Navy, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 8.dp))
        RoyalTag(label, color)
    }
}

@Composable
private fun PersonalDetails(m: JSONObject) {
    fun v(k: String) = m.optString(k).takeIf { it.isNotBlank() && it != "null" }
    val rows = listOfNotNull(
        v("mobile")?.let { "Mobile" to it }, v("alt_mobile")?.let { "Alternate mobile" to it },
        v("date_of_birth")?.let { "Date of birth" to it.take(10) }, v("blood_group")?.let { "Blood group" to it },
        v("marital_status")?.let { "Marital status" to it }, v("present_address")?.let { "Address" to it },
        v("qualification")?.let { "Qualification" to (it + (v("specialization")?.let { s -> " • $s" } ?: "")) },
        v("previous_company")?.let { "Previous work" to (it + (v("previous_designation")?.let { s -> " • $s" } ?: "")) },
        v("date_of_joining")?.let { "Joined" to it.take(10) },
        "Two-wheeler" to when (m.opt("two_wheeler")) { true -> "Yes"; false -> "No"; else -> "—" },
    )
    val docs = listOf("doc_resume" to "Resume", "doc_bank_passbook" to "Bank passbook", "doc_aadhar" to "Aadhaar", "doc_reference_aadhar" to "Reference Aadhaar", "has_passport_photo" to "Photo")
    ProfileCard("Personal details") {
        rows.forEach { (k, value) ->
            Row(Modifier.padding(vertical = 4.dp)) {
                Text(k, color = Muted2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(130.dp))
                Text(value, color = Navy, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Documents", color = Muted2, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            docs.forEach { (k, l) -> if (m.optBoolean(k)) RoyalTag("✓ $l", Success) else RoyalTag(l, Muted2) }
        }
        val refs = m.optJSONArray("references_json")?.length() ?: 0
        if (refs > 0) Text("$refs reference${if (refs > 1) "s" else ""} on file", color = Muted2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
    }
}

private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun shortDay(raw: String?): String =
    runCatching { LocalDate.parse(raw!!.take(10)).format(DateTimeFormatter.ofPattern("d MMM")) }.getOrDefault(raw.orEmpty())

private fun isPast(s: JSONObject): Boolean =
    runCatching { java.time.Instant.parse(s.optString("endsAt")).isBefore(java.time.Instant.now()) }.getOrDefault(false)

private fun istTimeRange(s: JSONObject): String = runCatching {
    val z = java.time.ZoneId.of("Asia/Kolkata")
    val f = DateTimeFormatter.ofPattern("h:mm a")
    java.time.Instant.parse(s.optString("startsAt")).atZone(z).format(f) + "–" + java.time.Instant.parse(s.optString("endsAt")).atZone(z).format(f)
}.getOrDefault("")
