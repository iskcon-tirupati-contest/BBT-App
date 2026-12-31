package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iskcon.bbt.ui.theme.AdminLine
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.NavyMid
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

private val GoldTile = listOf(Color(0xFFE9BE5E), Color(0xFFB98222))
private val NavyTile = listOf(NavyMid, NavyDeep)
private val SaffronTile = listOf(Saffron, SaffronDeep)
private val GreenTile = listOf(Color(0xFF34B36B), Success)

/** Admin dashboard: navy hero with greeting and today's revenue, 7-day bars, KPIs, alerts, shortcuts and a stall carousel. */
@Composable
fun AdminHomeTab(
    session: LiveSession,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
    onOpen: (AdminTab) -> Unit
) {
    val overview = session.overview
    val locations = overview?.optJSONObject("locations")
    val stockUnits = overview?.optJSONObject("stockUnits")
    val staffByRole = overview?.optJSONObject("staffByRole")
    val shiftsByStatus = overview?.optJSONObject("shiftsByStatus")
    val books = overview?.optJSONObject("books")
    val stalls = overview?.optJSONArray("stalls").toObjectList()

    val stallCount = locations?.optInt("stall") ?: 0
    val godownCount = locations?.optInt("godown") ?: 0
    val godownStock = stockUnits?.optLong("godown") ?: 0L
    val stallStock = stockUnits?.optLong("stall") ?: 0L
    val staffTotal = staffByRole?.keys()?.asSequence()?.sumOf { staffByRole.optInt(it) } ?: 0
    val openShifts = shiftsByStatus?.optInt("open") ?: 0
    val scheduledShifts = shiftsByStatus?.optInt("scheduled") ?: 0
    val booksTotal = books?.optInt("total") ?: 0
    val booksUnpriced = books?.optInt("unpriced") ?: 0

    // Last 7 days of sales (one request) for today's hero figure, the bar chart and per-stall today's takings.
    val today = remember { LocalDate.now(ZoneId.of("Asia/Kolkata")) }
    var week by remember { mutableStateOf<JSONObject?>(null) }
    var weekError by remember { mutableStateOf(false) }
    LaunchedEffect(overview, session.token) {
        if (session.token.isEmpty()) return@LaunchedEffect
        runCatching {
            JSONObject(
                request(
                    queryPath("/reports/sales-summary", mapOf("from" to today.minusDays(6).toString(), "to" to today.toString())),
                    session.token
                )
            )
        }.onSuccess { week = it; weekError = false }.onFailure { weekError = true }
    }
    val byDay = week?.optJSONArray("byDay").toObjectList()
    val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val perDay = days.map { d -> byDay.filter { it.optString("day").take(10) == d.toString() }.sumOf { it.optLong("total_paise") } }
    val todayRows = byDay.filter { it.optString("day").take(10) == today.toString() }
    val todayTotal = perDay.last()
    val todayBooks = todayRows.sumOf { it.optLong("books") }
    val todayTxns = todayRows.sumOf { it.optLong("txns") }
    val todayByStall = todayRows.associate { it.optString("location_name") to it.optLong("total_paise") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        AdminHero(
            name = session.displayName.ifBlank { session.username }.ifBlank { "Admin" },
            todayPaise = todayTotal, todayBooks = todayBooks, todayTxns = todayTxns,
            perDay = perDay, dayLabels = days.map { it.dayOfWeek.name.take(1) },
            loading = week == null && !weekError,
            busy = session.busy, onRefresh = onRefresh, onLogout = onLogout, bell = { NotificationBell(session) }
        )

        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            // KPI tiles
            Row(Modifier.staggerIn(1), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KpiTile("Open shifts", Modifier.weight(1f), Icons.Filled.Schedule, Success, live = openShifts > 0, sub = "$scheduledShifts scheduled") {
                    AnimatedCount(openShifts.toLong(), MaterialTheme.typography.headlineSmall, Navy)
                }
                KpiTile("Active staff", Modifier.weight(1f), Icons.Filled.Groups, Navy, sub = roleSummary(staffByRole)) {
                    AnimatedCount(staffTotal.toLong(), MaterialTheme.typography.headlineSmall, Navy)
                }
            }
            Row(Modifier.staggerIn(2), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KpiTile("Stall stock", Modifier.weight(1f), Icons.Filled.Storefront, SaffronDeep, sub = "$stallCount stalls") {
                    AnimatedCount(stallStock, MaterialTheme.typography.headlineSmall, Navy)
                }
                KpiTile("Godown stock", Modifier.weight(1f), Icons.Filled.Inventory, Gold, sub = "$godownCount godowns") {
                    AnimatedCount(godownStock, MaterialTheme.typography.headlineSmall, Navy)
                }
            }

            // Alerts
            val toApprove = session.purchasing?.optInt("pending_approval") ?: 0
            val toPack = session.restockList("pending")
            val tickets = session.openTickets
            if (toPack.isNotEmpty() || tickets.isNotEmpty()) Column(Modifier.staggerIn(3), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader("Restock")
                if (toPack.isNotEmpty()) AlertCard(
                    "Pack books for ${toPack.size} ${if (toPack.size == 1) "stall" else "stalls"}",
                    toPack.joinToString(", ") { it.optString("locationName") }
                ) { session.showRestock = true; onOpen(AdminTab.Shifts) }
                if (tickets.isNotEmpty()) AlertCard(
                    "${tickets.size} ${if (tickets.size == 1) "ticket" else "tickets"} from stalls",
                    "Missing or damaged books at " + tickets.map { it.optString("locationName") }.distinct().joinToString(", ")
                ) { session.showRestock = true; onOpen(AdminTab.Shifts) }
            }
            val joining = session.registrations.size
            val alerts = buildList {
                if (session.extensions.isNotEmpty()) add(Triple("${session.extensions.size} asking for more time", session.extensions.joinToString(", ") { it.optString("staffName") + " at " + it.optString("locationName") }, AdminTab.Shifts))
                if (joining > 0) add(Triple("$joining new staff registration${if (joining == 1) "" else "s"}", "Check the details and approve: " + session.registrations.joinToString(", ") { it.optString("full_name") }, AdminTab.Staff))
                if (toApprove > 0) add(Triple("$toApprove purchase order${if (toApprove == 1) "" else "s"} waiting for your approval", "The BBT admin can't send it to the supplier until you approve.", AdminTab.Purchases))
                if (booksUnpriced > 0) add(Triple("$booksUnpriced books have no price", "Sellers can't sell them. Set prices.", AdminTab.Books))
                if (openShifts == 0 && stallCount > 0) add(Triple("No shift is open", "Sellers can't sell until a shift is opened.", AdminTab.Shifts))
            }
            if (alerts.isNotEmpty()) Column(Modifier.staggerIn(3), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader("Needs attention")
                alerts.forEach { (title, sub, tab) -> AlertCard(title, sub) { if (tab == AdminTab.Staff) session.showApprovals = true; onOpen(tab) } }
            }

            // Shortcuts
            Column(Modifier.staggerIn(4), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionHeader("Manage")
                Card(
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(0.5.dp, AdminLine), elevation = CardDefaults.cardElevation(2.dp)
                ) {
                    Box(Modifier.padding(vertical = 14.dp, horizontal = 6.dp)) {
                        QuickActionGrid(
                            4,
                            listOf<@Composable (Modifier) -> Unit>(
                                { m -> QuickAction(Icons.Filled.Inventory, "Inventory", NavyTile, m) { onOpen(AdminTab.Stock) } },
                                { m -> QuickAction(Icons.Filled.Groups, "Staff", GoldTile, m, badge = if (joining > 0) "$joining" else null) { onOpen(AdminTab.Staff) } },
                                { m -> QuickAction(Icons.Filled.Schedule, "Allocate", GreenTile, m) { onOpen(AdminTab.Shifts) } },
                                { m -> QuickAction(Icons.Filled.Assessment, "Reports", SaffronTile, m) { onOpen(AdminTab.Reports) } },
                                { m ->
                                    QuickAction(
                                        Icons.AutoMirrored.Filled.MenuBook, "Books", SaffronTile, m,
                                        badge = if (booksUnpriced > 0) "$booksUnpriced" else null
                                    ) { onOpen(AdminTab.Books) }
                                },
                                { m -> QuickAction(Icons.Filled.Storefront, "Stalls", NavyTile, m) { onOpen(AdminTab.Stalls) } },
                                { m -> QuickAction(Icons.Filled.CurrencyRupee, "Payroll", GoldTile, m) { onOpen(AdminTab.Payroll) } },
                                { m ->
                                    QuickAction(
                                        Icons.Filled.LocalShipping, "Purchases", GreenTile, m,
                                        badge = if (toApprove > 0) "$toApprove" else null
                                    ) { onOpen(AdminTab.Purchases) }
                                }
                            )
                        )
                    }
                }
            }

            // Stall carousel
            Column(Modifier.staggerIn(5), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionHeader("Stalls", action = "Manage") { onOpen(AdminTab.Stalls) }
                if (stalls.isEmpty()) Muted("No stalls yet")
            }
        }
        if (stalls.isNotEmpty()) {
            val maxQty = stalls.maxOf { it.optInt("qty") }.coerceAtLeast(1)
            LazyRow(
                Modifier.staggerIn(6),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(stalls) { i, stall ->
                    StallCarouselCard(stall, todayByStall[stall.optString("name")] ?: 0L, maxQty, i) { onOpen(AdminTab.Stalls) }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Muted("$booksTotal titles in the catalogue")
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onRefresh) { Text("Refresh") }
        }
        Spacer(Modifier.height(8.dp))
    }
}

private fun roleSummary(staffByRole: JSONObject?): String {
    if (staffByRole == null) return ""
    val s = staffByRole.optInt("seller")
    val m = staffByRole.optInt("stall_manager")
    return listOfNotNull(s.takeIf { it > 0 }?.let { "$it sellers" }, m.takeIf { it > 0 }?.let { "$it managers" }).joinToString(" • ")
}

/** Deep navy hero: greeting, today's revenue counting up, and a 7-day gold bar chart that grows in. */
@Composable
private fun AdminHero(
    name: String,
    todayPaise: Long,
    todayBooks: Long,
    todayTxns: Long,
    perDay: List<Long>,
    dayLabels: List<String>,
    loading: Boolean,
    busy: Boolean,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
    bell: @Composable () -> Unit
) {
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp))
            .background(Brush.linearGradient(listOf(NavyDeep, Navy, NavyMid)))
    ) {
        RotatingMandala(Modifier.size(280.dp).align(Alignment.TopEnd).offset(x = 90.dp, y = (-90).dp), color = Gold, alpha = 0.16f)
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BbtEmblem(Modifier.size(34.dp))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text("Hare Krishna, " + istGreeting().lowercase(), color = GoldSoft, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    Text(name.trim().substringBefore(' '), color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                bell()
                IconButton(enabled = !busy, onClick = onRefresh, modifier = Modifier.size(42.dp)) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = GoldSoft) }
                IconButton(enabled = !busy, onClick = onLogout, modifier = Modifier.size(42.dp)) { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Logout", tint = GoldSoft) }
            }
            Spacer(Modifier.height(18.dp))
            Text("TODAY'S DISTRIBUTION", color = GoldSoft.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall, letterSpacing = 2.sp)
            if (loading) Box(Modifier.padding(top = 6.dp).width(180.dp).height(40.dp).clip(RoundedCornerShape(10.dp)).shimmer())
            else AnimatedRupees(
                todayPaise,
                style = MaterialTheme.typography.displaySmall.copy(fontFamily = FontFamily.Serif, fontSize = 42.sp),
                color = Color.White, fontWeight = FontWeight.Bold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                HeroPill("$todayBooks books")
                HeroPill("$todayTxns sales")
            }
            Spacer(Modifier.height(18.dp))
            WeekBars(perDay, dayLabels)
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Gold, Color.Transparent))))
    }
}

@Composable
private fun HeroPill(text: String) {
    Surface(color = Color.White.copy(alpha = 0.12f), shape = RoundedCornerShape(50), border = BorderStroke(0.6.dp, Gold.copy(alpha = 0.5f))) {
        Text(text, color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
    }
}

/** Seven gold bars (today brightest) that grow up from the baseline. */
@Composable
private fun WeekBars(values: List<Long>, labels: List<String>) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(values) { grow.snapTo(0f); grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L).toFloat()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Last 7 days", color = GoldSoft, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text(formatRupees(values.sum()), color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 12.dp))
        }
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().padding(end = 12.dp).height(64.dp)) {
            val n = values.size.coerceAtLeast(1)
            val slot = size.width / n
            val barW = slot * 0.52f
            values.forEachIndexed { i, v ->
                val h = (v / max) * size.height * grow.value
                val isToday = i == values.lastIndex
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.08f),
                    topLeft = Offset(i * slot + (slot - barW) / 2, 0f), size = Size(barW, size.height), cornerRadius = CornerRadius(8f, 8f)
                )
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        if (isToday) listOf(Color(0xFFFFD27A), Saffron) else listOf(GoldSoft, Gold.copy(alpha = 0.7f)),
                        startY = size.height - h, endY = size.height
                    ),
                    topLeft = Offset(i * slot + (slot - barW) / 2, size.height - h),
                    size = Size(barW, h.coerceAtLeast(3f)), cornerRadius = CornerRadius(8f, 8f)
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(end = 12.dp, top = 4.dp)) {
            labels.forEachIndexed { i, l ->
                Text(
                    if (i == labels.lastIndex) "Today" else l,
                    color = if (i == labels.lastIndex) Color.White else GoldSoft.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.labelSmall, fontWeight = if (i == labels.lastIndex) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun KpiTile(
    label: String,
    modifier: Modifier,
    icon: ImageVector,
    accent: Color,
    live: Boolean = false,
    sub: String = "",
    value: @Composable () -> Unit
) {
    Card(
        modifier, shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(0.5.dp, AdminLine), elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.weight(1f))
                if (live) PulseDot(Success, 7.dp)
            }
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            value()
            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun AlertCard(title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().bouncyClick(onClick = onClick)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFFFFF4DE), Color(0xFFFDE9C4))))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(Gold.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = Color(0xFF9A6A00), modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, color = Navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
            Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Navy)
    }
}

/** Stall card in the horizontal carousel: name, today's takings, stock bar relative to the fullest stall, staff count. */
@Composable
private fun StallCarouselCard(stall: JSONObject, todayPaise: Long, maxQty: Int, index: Int, onClick: () -> Unit) {
    val qty = stall.optInt("qty")
    val fill = remember { Animatable(0f) }
    LaunchedEffect(qty) { fill.animateTo(qty / maxQty.toFloat(), tween(900, delayMillis = 120 * index, easing = FastOutSlowInEasing)) }
    Column(
        Modifier.width(220.dp).bouncyClick(onClick = onClick)
            .shadow(6.dp, RoundedCornerShape(22.dp), ambientColor = Navy, spotColor = Navy)
            .clip(RoundedCornerShape(22.dp))
            .background(Color.White)
    ) {
        Box(Modifier.fillMaxWidth().height(70.dp).background(Brush.linearGradient(if (index % 2 == 0) listOf(Navy, NavyMid) else listOf(SaffronDeep, Saffron)))) {
            RotatingMandala(Modifier.size(120.dp).align(Alignment.CenterEnd).offset(x = 40.dp), color = Color.White, periodMs = 50000, alpha = 0.18f)
            Row(Modifier.align(Alignment.CenterStart).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Storefront, contentDescription = null, tint = GoldSoft)
                Text(stall.optString("name"), color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
            }
        }
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Today", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AnimatedRupees(todayPaise, MaterialTheme.typography.titleLarge, Navy)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Stock %,d".format(qty), style = MaterialTheme.typography.labelMedium, color = Navy, modifier = Modifier.weight(1f))
                Text("${stall.optInt("staff_count")} staff", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LinearProgressIndicator(
                progress = { fill.value },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = if (index % 2 == 0) Gold else SaffronDeep, trackColor = AdminLine
            )
        }
    }
}

@Composable
fun AdminProfileTab(
    session: LiveSession,
    onRefresh: () -> Unit,
    onLogout: () -> Unit
) {
    var confirmLogout by remember { mutableStateOf(false) }
    val name = session.displayName.ifBlank { session.username }
    val stalls = session.locations.count { it.optString("kind") == "stall" && it.optBoolean("active", true) }
    val staff = session.staff.count { it.optBoolean("active", true) && it.optString("role") != "super_admin" }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Identity card: gold-ringed initial, serif name, role ribbon.
        Box(
            Modifier.fillMaxWidth().staggerIn(0)
                .shadow(12.dp, RoundedCornerShape(26.dp), ambientColor = NavyDeep, spotColor = NavyDeep)
                .clip(RoundedCornerShape(26.dp)).background(RoyalNavy).shine(periodMs = 5000, alpha = 0.12f)
        ) {
            RotatingMandala(Modifier.size(220.dp).align(Alignment.TopEnd).offset(x = 70.dp, y = (-60).dp), alpha = 0.12f)
            Column(Modifier.fillMaxWidth().padding(vertical = 22.dp, horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                RingAvatar(name.ifBlank { "A" }, 84.dp)
                Spacer(Modifier.height(10.dp))
                Text(session.displayName.ifBlank { "—" }, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                Text("@" + session.username.ifBlank { "—" }, color = GoldSoft, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Surface(shape = RoundedCornerShape(50), color = Color.Transparent, border = BorderStroke(1.dp, Gold)) {
                    Row(Modifier.background(Gold.copy(alpha = 0.16f)).padding(horizontal = 14.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        PulseDot(Success, 7.dp)
                        Text(
                            "  " + roleLabel(session.role),
                            color = Color(0xFFFFE08A), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProfileFigure(stalls.toLong(), "stalls", Modifier.weight(1f))
                    ProfileFigure(staff.toLong(), "staff", Modifier.weight(1f))
                    ProfileFigure(session.qrs.size.toLong(), "UPI QRs", Modifier.weight(1f))
                }
            }
        }

        RoyalPanel("Account", Modifier.staggerIn(1), icon = Icons.Filled.Person) {
            KeyValue("Name", session.displayName.ifBlank { "—" })
            KeyValue("Username", session.username.ifBlank { "—" })
            KeyValue("Role", roleLabel(session.role))
            ProfileAction(Icons.Filled.Person, "My details", "Name, mobile, date of birth, photo, password", Navy, enabled = !session.busy) { session.message = ""; session.showMyProfile = true }
        }

        RoyalPanel("This device", Modifier.staggerIn(2), icon = Icons.Filled.Refresh) {
            ProfileAction(Icons.Filled.Refresh, "Refresh data", "Reload stalls, staff, books and stock", Navy, enabled = !session.busy, onClick = onRefresh)
            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(GoldSoft.copy(alpha = 0.6f)))
            ProfileAction(Icons.AutoMirrored.Filled.Logout, "Log out", "Sign out of this phone", Danger, enabled = !session.busy) { confirmLogout = true }
        }

        Text(
            "BBT Tirupati • version ${com.iskcon.bbt.BuildConfig.VERSION_NAME}",
            color = Muted2, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Serif,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp).staggerIn(3),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
    if (confirmLogout) RoyalDialog(
        kicker = "Account", title = "Log out?", onDismiss = { confirmLogout = false },
        confirm = "Log out", onConfirm = { confirmLogout = false; onLogout() }
    ) {
        Text("You'll need your username and password to sign in again on this phone.", color = Muted2)
    }
}

@Composable
private fun ProfileFigure(value: Long, label: String, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = Color.White.copy(alpha = 0.10f), border = BorderStroke(0.6.dp, Gold.copy(alpha = 0.3f))) {
        Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedCount(value, MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold), Color.White)
            Text(label, color = Gold, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ProfileAction(icon: ImageVector, title: String, sub: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).bouncyClick(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(color.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, color = color, fontWeight = FontWeight.SemiBold)
            Text(sub, color = Muted2, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Muted2)
    }
}

@Composable
internal fun AdminMetricGrid(items: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) ->
                    Card(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        border = BorderStroke(0.5.dp, AdminLine)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            Text(value, style = MaterialTheme.typography.titleMedium, color = Navy)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

internal fun JSONArray?.toObjectList(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).map { getJSONObject(it) }
}

internal fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }
}
