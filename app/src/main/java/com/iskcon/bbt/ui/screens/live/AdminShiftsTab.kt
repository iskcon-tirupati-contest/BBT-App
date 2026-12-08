package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.NavyMid
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

/*
 * Staff Allocation (admin): pick a day and Morning/Evening, see every stall as a coloured tile
 * (green 2+, amber 1, red 0), open a stall to assign people, or Auto Allocate / Copy Yesterday.
 * Past dates are view-only (the server refuses changes too).
 */

private val AllocCream = Color(0xFFFAF6EF)
private val MorningGrad = listOf(Color(0xFFFFF1C9), Color(0xFFFFD978))
private val EveningGrad = listOf(Color(0xFFEDEBFF), Color(0xFFD6D2FF))
private val TileGreen = listOf(Color(0xFFF1FAF2), Color(0xFFDDF2E0))
private val TileAmber = listOf(Color(0xFFFFF8E6), Color(0xFFFDEBC0))
private val TileRed = listOf(Color(0xFFFFF1F1), Color(0xFFFBD9D9))
private val Amber = Color(0xFFF2A100)
private val Muted2 = Color(0xFF64748B)
private val Lavender = Color(0xFF6B5FD3)
private const val TARGET_PER_STALL = 2

private enum class DayShift(val label: String, val range: String, val start: String, val end: String, val icon: ImageVector) {
    Morning("Morning Shift", "8:00 AM – 2:00 PM", "08:00", "14:00", Icons.Filled.WbSunny),
    Evening("Evening Shift", "2:00 PM – 8:00 PM", "14:00", "20:00", Icons.Filled.DarkMode)
}

private enum class AllocView(val label: String, val icon: ImageVector) {
    Stalls("Stalls", Icons.Filled.Storefront), Staff("Staff", Icons.Filled.Groups), Summary("Summary", Icons.Filled.BarChart)
}

private data class StallTile(
    val locationId: String,
    val name: String,
    val code: String,
    val shift: JSONObject?,
    val memberIds: List<String>,
    val memberNames: List<String>
) {
    val live: Boolean get() = shift?.optString("status") == "open"
}

/** One stall's new member list from Auto Allocate / Copy Yesterday, shown for confirmation before saving. */
private data class PlanItem(val tile: StallTile, val staffIds: List<String>, val added: List<String>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminShiftsTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onLogout: (() -> Unit)? = null
) {
    val ist = ZoneId.of("Asia/Kolkata")
    val today = remember { LocalDate.now(ist) }
    var selectedDate by remember { mutableStateOf(today) }
    var dayShift by remember { mutableStateOf(DayShift.Morning) }
    var view by remember { mutableStateOf(AllocView.Stalls) }
    var showPicker by remember { mutableStateOf(false) }
    var detailStallId by remember { mutableStateOf<String?>(null) }
    var plan by remember { mutableStateOf<Pair<String, List<PlanItem>>?>(null) }
    var celebrate by remember { mutableStateOf(false) }
    /** Keeps the stall shown while the detail screen slides out. */
    var lastDetail by remember { mutableStateOf<String?>(null) }
    if (detailStallId != null) lastDetail = detailStallId

    val past = selectedDate.isBefore(today)
    val dateKey = selectedDate.toString()
    val stalls = remember(session.locations) {
        session.locations.filter { it.optString("kind") == "stall" && it.optBoolean("active", true) }
            .sortedBy { it.optString("name").lowercase() }
    }
    val workers = remember(session.staff) {
        session.staff.filter { it.optBoolean("active", true) && it.optString("role") in listOf("seller", "stall_manager") }
            .sortedBy { staffLabel(it).lowercase() }
    }
    val dayShifts = remember(session.shifts, dateKey) { session.shifts.filter { businessDayIst(it) == dateKey } }
    fun tilesFor(kind: DayShift): List<StallTile> = stalls.map { loc ->
        val id = loc.optString("id")
        val shift = dayShifts.firstOrNull { it.optString("location_id") == id && matchesDayShift(it, kind) && it.optString("status") != "cancelled" }
        val ids = shift?.optJSONArray("member_ids").toStringList()
        StallTile(id, loc.optString("name"), loc.optString("code").takeIf { it.isNotBlank() && it != "null" }.orEmpty(), shift, ids, resolveMemberNames(shift, ids, session.staff))
    }
    val tiles = remember(stalls, dayShifts, dayShift, session.staff) { tilesFor(dayShift) }
    val allocatedIds = tiles.flatMap { it.memberIds }.toSet()
    val unallocated = workers.filter { it.optString("id") !in allocatedIds }

    fun applyPlan(items: List<PlanItem>) {
        items.forEach { p ->
            patchLocalAllocation(session, p.tile.locationId, p.tile.name, dateKey, dayShift, p.tile.shift, p.staffIds,
                p.staffIds.map { id -> session.staff.firstOrNull { it.optString("id") == id }?.let(::staffLabel) ?: id })
        }
        celebrate = true
        run {
            try {
                items.forEach { p -> allocateStall(session, submit, p.tile.locationId, dateKey, dayShift, p.staffIds) }
                session.message = "Saved allocation for ${items.size} ${if (items.size == 1) "stall" else "stalls"}"
            } catch (e: Exception) {
                runCatching { refreshAll() }
                throw e
            }
        }
    }

    Box(Modifier.fillMaxSize().background(AllocCream)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    AllocationHero(
                        enabled = !session.busy,
                        onRefresh = { run { refreshAll() } },
                        onLogout = onLogout
                    ) {
                        DateSelector(
                            date = selectedDate, today = today,
                            onShift = { days -> selectedDate = selectedDate.plusDays(days); detailStallId = null },
                            onToday = { selectedDate = today },
                            onPick = { showPicker = true }
                        )
                    }
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AnimatedVisibility(past) { PastBanner() }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            DayShift.values().forEach { k ->
                                val count = if (k == dayShift) tiles.sumOf { it.memberIds.size } else tilesFor(k).sumOf { it.memberIds.size }
                                ShiftCard(k, selected = dayShift == k, staffCount = count, modifier = Modifier.weight(1f)) { dayShift = k }
                            }
                        }
                        SegmentedTabs(view) { view = it }
                    }
                }
            }

            when (view) {
                AllocView.Stalls -> {
                    if (stalls.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyNote("No active stalls yet. Add stalls under More → Stalls.") }
                    itemsIndexed(tiles, key = { _, t -> "tile-${t.locationId}-${dayShift}-$dateKey" }) { i, t ->
                        Box(Modifier.padding(start = if (i % 3 == 0) 14.dp else 0.dp, end = if (i % 3 == 2) 14.dp else 0.dp)) {
                            StallTileCard(t, Modifier.staggerIn(i.coerceAtMost(12), 35)) { detailStallId = t.locationId }
                        }
                    }
                }
                AllocView.Staff -> item(span = { GridItemSpan(maxLineSpan) }) {
                    StaffOverview(workers, tiles) { stallId -> detailStallId = stallId }
                }
                AllocView.Summary -> item(span = { GridItemSpan(maxLineSpan) }) {
                    SummaryTable(tilesFor(DayShift.Morning), tilesFor(DayShift.Evening))
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(horizontal = 14.dp).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SummaryStrip(stalls.size, allocatedIds.size, unallocated.size)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ActionButton("Auto Allocate", Icons.Filled.AutoAwesome, gold = false, enabled = !past && !session.busy, modifier = Modifier.weight(1f)) {
                            plan = "Auto Allocate" to autoPlan(tiles, unallocated)
                        }
                        ActionButton("Copy Yesterday", Icons.Filled.ContentCopy, gold = true, enabled = !past && !session.busy, modifier = Modifier.weight(1f)) {
                            val y = selectedDate.minusDays(1).toString()
                            val yShifts = session.shifts.filter { businessDayIst(it) == y && matchesDayShift(it, dayShift) }
                            plan = "Copy Yesterday" to copyPlan(tiles, yShifts, workers.map { it.optString("id") }.toSet())
                        }
                    }
                    if (session.message.isNotEmpty()) Text(session.message, color = Muted2, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        AnimatedVisibility(
            visible = detailStallId != null,
            enter = slideInHorizontally(tween(340, easing = FastOutSlowInEasing)) { it } + fadeIn(),
            exit = slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { it } + fadeOut()
        ) {
            val id = lastDetail
            val stallTiles = DayShift.values().associateWith { k -> if (k == dayShift) tiles else tilesFor(k) }
            if (id != null) StallDetail(
                session = session,
                stallId = id,
                date = selectedDate,
                locked = past,
                dayShift = dayShift,
                tilesByShift = stallTiles,
                workers = workers,
                onShift = { dayShift = it },
                onClose = { detailStallId = null },
                onSave = { tile, ids -> detailStallId = null; applyPlan(listOf(PlanItem(tile, ids, emptyList()))) }
            )
        }

        AnimatedVisibility(celebrate, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut(), modifier = Modifier.align(Alignment.Center)) {
            Surface(shape = RoundedCornerShape(28.dp), color = Color.White, shadowElevation = 18.dp) {
                Column(Modifier.padding(horizontal = 28.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    SuccessBurst(size = 96.dp)
                    Text("Allocation saved", color = Navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        LaunchedEffect(celebrate) { if (celebrate) { delay(1400); celebrate = false } }
    }

    if (showPicker) {
        val millis = selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = millis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { selectedDate = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    detailStallId = null
                    showPicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Cancel") } }
        ) { DatePicker(state = pickerState) }
    }

    plan?.let { (title, items) ->
        AlertDialog(
            onDismissRequest = { plan = null },
            icon = { Icon(if (title == "Auto Allocate") Icons.Filled.AutoAwesome else Icons.Filled.ContentCopy, contentDescription = null, tint = SaffronDeep) },
            title = { Text(title) },
            text = {
                if (items.isEmpty()) Text(
                    if (title == "Auto Allocate") "Nothing to do: every stall already has $TARGET_PER_STALL or more, or no one is free."
                    else "Nothing to copy: yesterday's ${dayShift.label.lowercase()} had no allocation for the empty stalls, or those people are already busy."
                )
                else Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${dayShift.label} • ${selectedDate.format(DateTimeFormatter.ofPattern("EEE, d MMM"))}", color = Muted2)
                    items.forEach { p ->
                        Column {
                            Text(p.tile.name, fontWeight = FontWeight.Bold, color = Navy)
                            Text("+ " + p.added.joinToString(", ") { id -> session.staff.firstOrNull { it.optString("id") == id }?.let(::staffLabel) ?: id }, color = Success, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (title == "Copy Yesterday") Text("Only empty stalls are filled; existing allocations are kept.", color = Muted2, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                if (items.isNotEmpty()) TextButton(onClick = { plan = null; applyPlan(items) }) { Text("Allocate ${items.sumOf { it.added.size }}") }
                else TextButton(onClick = { plan = null }) { Text("OK") }
            },
            dismissButton = { if (items.isNotEmpty()) TextButton(onClick = { plan = null }) { Text("Cancel") } }
        )
    }
}

/** Fill stalls below the target, home-stall people first, from those not allocated in this window. */
private fun autoPlan(tiles: List<StallTile>, free: List<JSONObject>): List<PlanItem> {
    val pool = free.toMutableList()
    val out = mutableListOf<PlanItem>()
    tiles.sortedBy { it.memberIds.size }.forEach { t ->
        val added = mutableListOf<String>()
        while (t.memberIds.size + added.size < TARGET_PER_STALL && pool.isNotEmpty()) {
            val pick = pool.firstOrNull { it.optJSONArray("location_ids").toStringList().contains(t.locationId) } ?: pool.first()
            pool.remove(pick)
            added += pick.optString("id")
        }
        if (added.isNotEmpty()) out += PlanItem(t, t.memberIds + added, added)
    }
    return out
}

/** Empty stalls get yesterday's people for the same shift, if they're active and not busy today. */
private fun copyPlan(tiles: List<StallTile>, yesterday: List<JSONObject>, activeIds: Set<String>): List<PlanItem> {
    val busy = tiles.flatMap { it.memberIds }.toMutableSet()
    return tiles.filter { it.memberIds.isEmpty() }.mapNotNull { t ->
        val ids = yesterday.firstOrNull { it.optString("location_id") == t.locationId }?.optJSONArray("member_ids").toStringList()
            .filter { it in activeIds && it !in busy }
        busy += ids
        if (ids.isEmpty()) null else PlanItem(t, ids, ids)
    }
}

// ---------------------------------------------------------------- overview pieces

/** Navy hero: lotus lock-up, temple silhouette, slow mandala, title, and the date bar riding on its edge. */
@Composable
private fun AllocationHero(enabled: Boolean, onRefresh: () -> Unit, onLogout: (() -> Unit)?, bottom: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(232.dp)
                .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                .background(Brush.verticalGradient(listOf(NavyDeep, Navy, NavyMid, Color(0xFF3B4F7A))))
        ) {
            RotatingMandala(Modifier.size(260.dp).align(Alignment.TopEnd).offset(x = 70.dp, y = (-60).dp), color = Gold, alpha = 0.14f)
            TempleSilhouette(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 34.dp).size(width = 120.dp, height = 120.dp))
            Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LotusEmblem(Modifier.size(42.dp))
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text("BBT", color = Color.White, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 26.sp)
                        Text("Book Stall & Godown", color = GoldSoft, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(enabled = enabled, onClick = onRefresh) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = GoldSoft) }
                    if (onLogout != null) IconButton(enabled = enabled, onClick = onLogout) { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Logout", tint = GoldSoft) }
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.staggerIn(1)) {
                    Icon(Icons.Filled.Groups, contentDescription = null, tint = Gold, modifier = Modifier.size(30.dp))
                    Text("  Staff Allocation", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif)
                }
                Text("Assign staff to stalls and shifts", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 2.dp).staggerIn(2))
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 14.dp).offset(y = 26.dp)) { bottom() }
    }
    Spacer(Modifier.height(26.dp))
}

/** Gold temple gopuram drawn in code: tiers narrowing to a kalasha, glowing softly. */
@Composable
private fun TempleSilhouette(modifier: Modifier) {
    val glow = rememberInfiniteTransition(label = "temple")
    val a by glow.animateFloat(0.55f, 0.85f, infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "a")
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val brush = Brush.verticalGradient(listOf(Color(0xFFFFE6A6).copy(alpha = a), Gold.copy(alpha = a * 0.9f), Color(0xFFB8862B).copy(alpha = a * 0.8f)))
        drawCircle(Gold.copy(alpha = 0.18f * a), radius = w * 0.55f, center = Offset(w / 2, h * 0.45f))
        val tiers = 5
        for (i in 0 until tiers) {
            val top = h * (0.18f + i * 0.14f)
            val bottomY = top + h * 0.15f
            val half = w * (0.12f + i * 0.075f)
            val p = Path().apply {
                moveTo(w / 2 - half * 0.85f, top); lineTo(w / 2 + half * 0.85f, top)
                lineTo(w / 2 + half, bottomY); lineTo(w / 2 - half, bottomY); close()
            }
            drawPath(p, brush)
        }
        drawRect(brush, topLeft = Offset(w * 0.18f, h * 0.88f), size = androidx.compose.ui.geometry.Size(w * 0.64f, h * 0.1f))
        drawCircle(brush, radius = w * 0.06f, center = Offset(w / 2, h * 0.12f))
        drawRect(brush, topLeft = Offset(w / 2 - w * 0.01f, 0f), size = androidx.compose.ui.geometry.Size(w * 0.02f, h * 0.08f))
    }
}

/** White pill: ‹  📅 Tue, 24 Nov 2026  › — the date slides left/right as you move. */
@Composable
private fun DateSelector(date: LocalDate, today: LocalDate, onShift: (Long) -> Unit, onToday: () -> Unit, onPick: () -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = Color.White, shadowElevation = 10.dp, border = BorderStroke(1.dp, Gold.copy(alpha = 0.35f)), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onShift(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous day", tint = Navy) }
            Box(Modifier.width(1.dp).height(26.dp).background(GoldSoft))
            AnimatedContent(
                targetState = date,
                transitionSpec = {
                    val dir = if (targetState.isAfter(initialState)) 1 else -1
                    (slideInHorizontally(tween(280)) { w -> dir * w / 3 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(280)) { w -> -dir * w / 3 } + fadeOut(tween(160)))
                },
                modifier = Modifier.weight(1f),
                label = "date"
            ) { d ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = onPick).padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = Navy, modifier = Modifier.size(20.dp))
                    Text("  " + d.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy")), color = Navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    when {
                        d == today -> Text("  Today", color = Success, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        d.isBefore(today) -> Icon(Icons.Filled.Lock, contentDescription = "View only", tint = Muted2, modifier = Modifier.padding(start = 6.dp).size(16.dp))
                    }
                }
            }
            if (date != today) TextButton(onClick = onToday) { Text("Today", color = SaffronDeep) }
            Box(Modifier.width(1.dp).height(26.dp).background(GoldSoft))
            IconButton(onClick = { onShift(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next day", tint = Navy) }
        }
    }
}

@Composable
private fun PastBanner() {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFEFF1F6)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Lock, contentDescription = null, tint = Navy, modifier = Modifier.size(18.dp))
        Text("  Past date: view only. Allocation can be changed for today and later.", color = Navy, style = MaterialTheme.typography.bodySmall)
    }
}

/** Morning (gold, slowly turning sun) / Evening (lavender moon) card; the chosen one lifts and gets a navy edge and a pointer. */
@Composable
private fun ShiftCard(kind: DayShift, selected: Boolean, staffCount: Int, modifier: Modifier, onClick: () -> Unit) {
    val lift by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), label = "lift")
    val edge by animateColorAsState(if (selected) Navy else Color.Transparent, tween(220), label = "edge")
    val spin = rememberInfiniteTransition(label = "sun")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "angle")
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth()
                .graphicsLayer { scaleX = 0.96f + 0.04f * lift; scaleY = 0.96f + 0.04f * lift; translationY = -4.dp.toPx() * lift }
                .bouncyClick(onClick = onClick)
                .shadow((2 + 8 * lift).dp, RoundedCornerShape(18.dp), ambientColor = if (kind == DayShift.Morning) Gold else Lavender, spotColor = if (kind == DayShift.Morning) Gold else Lavender)
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(if (kind == DayShift.Morning) MorningGrad else EveningGrad))
                .border(2.dp, edge, RoundedCornerShape(18.dp))
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    kind.icon, contentDescription = null,
                    tint = if (kind == DayShift.Morning) Color(0xFFE08A00) else Lavender,
                    modifier = Modifier.size(34.dp).then(if (kind == DayShift.Morning && selected) Modifier.rotate(angle) else Modifier)
                )
                Column(Modifier.padding(start = 10.dp)) {
                    Text(kind.label, color = Navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Text(kind.range, color = Navy.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    Text("$staffCount staff", color = Navy, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        // Pointer under the chosen card, like a speech bubble tail.
        Box(
            Modifier.size(width = 18.dp, height = 9.dp).graphicsLayer { alpha = lift }
                .background(if (kind == DayShift.Morning) MorningGrad.last() else EveningGrad.last(), GenericShape { s, _ -> moveTo(0f, 0f); lineTo(s.width, 0f); lineTo(s.width / 2, s.height); close() })
        )
    }
}

/** Stalls | Staff | Summary with a navy pill that springs to the chosen tab. */
@Composable
private fun SegmentedTabs(selected: AllocView, onSelect: (AllocView) -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = Color.White, shadowElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(50.dp).padding(4.dp)) {
            val slot = maxWidth / AllocView.values().size
            val x by animateDpAsState(slot * selected.ordinal, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow), label = "seg")
            Box(Modifier.offset(x = x).width(slot).fillMaxHeight().shadow(4.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(Brush.verticalGradient(listOf(NavyMid, NavyDeep))))
            Row(Modifier.fillMaxSize()) {
                AllocView.values().forEach { v ->
                    val on = v == selected
                    val tint by animateColorAsState(if (on) Color.White else Navy, tween(200), label = "segTint")
                    Row(
                        Modifier.weight(1f).fillMaxHeight().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(v) },
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(v.icon, contentDescription = null, tint = if (on) Gold else Navy, modifier = Modifier.size(20.dp))
                        Text("  ${v.label}", color = tint, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}

private fun tileColors(n: Int) = when { n >= TARGET_PER_STALL -> TileGreen; n == 1 -> TileAmber; else -> TileRed }
private fun tileAccent(n: Int) = when { n >= TARGET_PER_STALL -> Success; n == 1 -> Amber; else -> Danger }

/** Coloured stall tile: icon, name, status icon and "n Staff"; a live dot when the shift is open. */
@Composable
private fun StallTileCard(t: StallTile, modifier: Modifier, onClick: () -> Unit) {
    val n = t.memberIds.size
    val accent = tileAccent(n)
    Box(
        modifier.fillMaxWidth().heightIn(min = 112.dp).bouncyClick(onClick = onClick)
            .shadow(4.dp, RoundedCornerShape(16.dp), ambientColor = accent, spotColor = accent)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.verticalGradient(tileColors(n)))
            .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
            .padding(vertical = 12.dp, horizontal = 6.dp)
    ) {
        if (t.live) Box(Modifier.align(Alignment.TopEnd)) { PulseDot(Success, 7.dp) }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Filled.Storefront, contentDescription = null, tint = Color(0xFFD08A1E), modifier = Modifier.size(26.dp))
            Text(t.name, color = Navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    when { n >= TARGET_PER_STALL -> Icons.Filled.CheckCircle; n == 1 -> Icons.Filled.Error; else -> Icons.Filled.Warning },
                    contentDescription = null, tint = accent, modifier = Modifier.size(18.dp)
                )
                Text(" $n Staff", color = Navy, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Everyone who can work a stall, with where they are this shift (tap to open that stall). */
@Composable
private fun StaffOverview(workers: List<JSONObject>, tiles: List<StallTile>, onOpen: (String) -> Unit) {
    val at = tiles.flatMap { t -> t.memberIds.map { it to t } }.toMap()
    Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (workers.isEmpty()) EmptyNote("No active sellers or stall managers yet.")
        workers.sortedBy { if (at.containsKey(it.optString("id"))) 1 else 0 }.forEachIndexed { i, w ->
            val tile = at[w.optString("id")]
            PersonRow(w, Modifier.staggerIn(i.coerceAtMost(10), 30), onClick = tile?.let { { onOpen(it.locationId) } }) {
                if (tile != null) Chip(tile.name, Success) else Chip("Unallocated", Danger)
            }
        }
    }
}

/** Per stall: morning and evening head-count with coloured dots, plus totals. */
@Composable
private fun SummaryTable(morning: List<StallTile>, evening: List<StallTile>) {
    Surface(shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 3.dp, modifier = Modifier.padding(horizontal = 14.dp).fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                Text("Stall", color = Muted2, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text("Morning", color = Muted2, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(76.dp), textAlign = TextAlign.Center)
                Text("Evening", color = Muted2, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(76.dp), textAlign = TextAlign.Center)
            }
            morning.forEachIndexed { i, m ->
                val e = evening.getOrNull(i)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.staggerIn(i.coerceAtMost(10), 30)) {
                    Text(m.name, color = Navy, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    CountDot(m.memberIds.size, Modifier.width(76.dp))
                    CountDot(e?.memberIds?.size ?: 0, Modifier.width(76.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(GoldSoft))
            Row {
                Text("Total", color = Navy, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("${morning.sumOf { it.memberIds.size }}", color = Navy, fontWeight = FontWeight.Bold, modifier = Modifier.width(76.dp), textAlign = TextAlign.Center)
                Text("${evening.sumOf { it.memberIds.size }}", color = Navy, fontWeight = FontWeight.Bold, modifier = Modifier.width(76.dp), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun CountDot(n: Int, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(tileAccent(n)))
        Text("  $n", color = Navy)
    }
}

/** Stalls • Allocated • Unallocated, counting up. */
@Composable
private fun SummaryStrip(stalls: Int, allocated: Int, unallocated: Int) {
    Surface(shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            StatCell(Icons.Filled.Storefront, Color(0xFFD08A1E), Color(0xFFFFF3DC), stalls, "Stalls", Modifier.weight(1f))
            Box(Modifier.width(1.dp).height(36.dp).background(GoldSoft))
            StatCell(Icons.Filled.Groups, Color(0xFF2F5BD3), Color(0xFFE6EEFF), allocated, "Allocated", Modifier.weight(1f))
            Box(Modifier.width(1.dp).height(36.dp).background(GoldSoft))
            StatCell(Icons.Filled.Groups, Danger, Color(0xFFFDE8E8), unallocated, "Unallocated", Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatCell(icon: ImageVector, tint: Color, bg: Color, value: Int, label: String, modifier: Modifier) {
    Row(modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(bg), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.padding(start = 6.dp)) {
            AnimatedCount(value.toLong(), MaterialTheme.typography.titleLarge, Navy)
            Text(label, color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun ActionButton(text: String, icon: ImageVector, gold: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(50.dp).bouncyClick(enabled = enabled, onClick = onClick)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .shadow(if (gold) 5.dp else 2.dp, RoundedCornerShape(25.dp), ambientColor = Gold, spotColor = Gold)
            .clip(RoundedCornerShape(25.dp))
            .background(if (gold) Brush.verticalGradient(listOf(Color(0xFFFFE08A), Color(0xFFF2B53A))) else Brush.verticalGradient(listOf(Color.White, Color.White)))
            .border(1.5.dp, if (gold) Color(0xFFE0A12A) else Navy, RoundedCornerShape(25.dp))
            .then(if (gold && enabled) Modifier.shine(periodMs = 4200, alpha = 0.25f) else Modifier),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Navy, modifier = Modifier.size(20.dp))
        Text("  $text", color = Navy, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EmptyNote(text: String) {
    Text(text, color = Muted2, modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center)
}

// ---------------------------------------------------------------- stall detail

/** Full-screen "Allocate Staff" for one stall: shift switch, assigned list (× to remove), add list with filters, Save. */
@Composable
private fun StallDetail(
    session: LiveSession,
    stallId: String,
    date: LocalDate,
    locked: Boolean,
    dayShift: DayShift,
    tilesByShift: Map<DayShift, List<StallTile>>,
    workers: List<JSONObject>,
    onShift: (DayShift) -> Unit,
    onClose: () -> Unit,
    onSave: (StallTile, List<String>) -> Unit
) {
    val tile = tilesByShift[dayShift]?.firstOrNull { it.locationId == stallId } ?: return
    val shiftStatus = tile.shift?.optString("status").orEmpty()
    val editable = !locked && (shiftStatus.isBlank() || shiftStatus == "scheduled" || shiftStatus == "open")
    var draft by remember(stallId, dayShift, date, tile.memberIds) { mutableStateOf(tile.memberIds) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(0) } // 0 All, 1 Available, 2 This stall
    var confirmLeave by remember { mutableStateOf<(() -> Unit)?>(null) }
    val dirty = draft != tile.memberIds

    val elsewhere: Map<String, String> = tilesByShift[dayShift].orEmpty()
        .filter { it.locationId != stallId }
        .flatMap { t -> t.memberIds.map { it to t.name } }.toMap()
    fun byId(id: String) = workers.firstOrNull { it.optString("id") == id } ?: session.staff.firstOrNull { it.optString("id") == id }
    fun matches(w: JSONObject) = query.isBlank() || listOf("full_name", "display_name", "username", "employee_code", "mobile").any { w.optString(it).contains(query.trim(), ignoreCase = true) }
    val candidates = workers.filter { it.optString("id") !in draft && matches(it) }
    val available = candidates.filter { it.optString("id") !in elsewhere }
    val homeStall = candidates.filter { it.optJSONArray("location_ids").toStringList().contains(stallId) }
    val shown = when (filter) { 1 -> available; 2 -> homeStall; else -> candidates }
        .sortedBy { if (it.optString("id") in elsewhere) 1 else 0 }

    fun guard(next: () -> Unit) { if (dirty && editable) confirmLeave = next else next() }
    androidx.activity.compose.BackHandler { guard(onClose) }

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(NavyDeep, Navy)))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { guard(onClose) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text("Allocate Staff", color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif)
                Text(date.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy")), color = GoldSoft, style = MaterialTheme.typography.bodySmall)
            }
            if (!editable) Surface(color = Color.White.copy(alpha = 0.14f), shape = RoundedCornerShape(50)) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = GoldSoft, modifier = Modifier.size(14.dp))
                    Text(" View only", color = GoldSoft, style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.width(8.dp))
        }

        Column(
            Modifier.fillMaxSize().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(AllocCream)
        ) {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "head") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StallHeaderCard(tile, draft.size)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            DayShift.values().forEach { k ->
                                val n = tilesByShift[k]?.firstOrNull { it.locationId == stallId }?.memberIds?.size ?: 0
                                ShiftCard(k, selected = k == dayShift, staffCount = if (k == dayShift) draft.size else n, modifier = Modifier.weight(1f)) { if (k != dayShift) guard { onShift(k) } }
                            }
                        }
                        if (!editable) Text(
                            if (locked) "This date has passed. Allocation is kept as history and can't be changed." else "This shift is closed and can't be changed.",
                            color = Muted2, style = MaterialTheme.typography.bodySmall
                        )
                        SectionTitleRow("Assigned Staff (${draft.size})", null)
                    }
                }
                if (draft.isEmpty()) item(key = "none") {
                    Text("No one assigned yet. Add staff below.", color = Muted2, modifier = Modifier.padding(vertical = 8.dp).animateItem())
                }
                items(draft, key = { "a-$it" }) { id ->
                    val w = byId(id)
                    AssignedRow(
                        name = w?.let(::staffLabel) ?: tile.memberNames.getOrNull(tile.memberIds.indexOf(id)) ?: "Staff",
                        code = w?.optString("employee_code").orEmpty(),
                        editable = editable,
                        modifier = Modifier.animateItem()
                    ) { draft = draft - id }
                }
                if (editable) {
                    item(key = "add-head") {
                        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(GoldSoft))
                            SectionTitleRow("Add Staff", Icons.Filled.PersonAdd)
                            OutlinedTextField(
                                query, { query = it }, singleLine = true, placeholder = { Text("Search staff…") },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Navy) },
                                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear") } },
                                shape = RoundedCornerShape(26.dp),
                                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White, unfocusedBorderColor = GoldSoft, focusedBorderColor = Navy),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AdminChip("All", filter == 0) { filter = 0 }
                                AdminChip("Available (${available.size})", filter == 1) { filter = 1 }
                                AdminChip("This Stall (${homeStall.size})", filter == 2) { filter = 2 }
                            }
                        }
                    }
                    if (shown.isEmpty()) item(key = "no-cand") { Text("No matching staff", color = Muted2, modifier = Modifier.padding(8.dp).animateItem()) }
                    items(shown, key = { "c-${it.optString("id")}" }) { w ->
                        val busyAt = elsewhere[w.optString("id")]
                        CandidateRow(w, busyAt, Modifier.animateItem()) { draft = draft + w.optString("id") }
                    }
                }
            }
            if (editable) Box(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 12.dp)) {
                SaffronButton(
                    when {
                        !dirty -> "Save Allocation"
                        draft.isEmpty() -> "Save: clear this stall"
                        else -> "Save Allocation (${draft.size})"
                    },
                    enabled = dirty && !session.busy && session.pending.isEmpty(),
                    onClick = { onSave(tile, draft) }
                )
            }
        }
    }

    confirmLeave?.let { next ->
        AlertDialog(
            onDismissRequest = { confirmLeave = null },
            title = { Text("Discard changes?") },
            text = { Text("Your changes to ${tile.name} are not saved.") },
            confirmButton = { TextButton(onClick = { confirmLeave = null; next() }) { Text("Discard", color = Danger) } },
            dismissButton = { TextButton(onClick = { confirmLeave = null }) { Text("Keep editing") } }
        )
    }
}

@Composable
private fun StallHeaderCard(tile: StallTile, count: Int) {
    Surface(shape = RoundedCornerShape(20.dp), color = Color.White, shadowElevation = 4.dp, modifier = Modifier.fillMaxWidth().staggerIn(0)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(54.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFFFF3DC)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Storefront, contentDescription = null, tint = Color(0xFFD08A1E), modifier = Modifier.size(30.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(tile.name, color = Navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (tile.code.isNotBlank()) Text(tile.code + "  ", color = Muted2, style = MaterialTheme.typography.bodyMedium)
                    if (tile.live) { PulseDot(Success, 6.dp); Text("Shift live", color = Success, style = MaterialTheme.typography.labelMedium) }
                }
            }
            AnimatedContent(count > 0, label = "allocChip") { ok ->
                if (ok) Chip("✓ Allocated", Success, solid = true) else Chip("Unallocated", Danger, solid = true)
            }
        }
    }
}

@Composable
private fun SectionTitleRow(title: String, icon: ImageVector?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, contentDescription = null, tint = Navy, modifier = Modifier.size(22.dp).padding(end = 2.dp))
        Text(if (icon != null) " $title" else title, color = Navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun AssignedRow(name: String, code: String, editable: Boolean, modifier: Modifier, onRemove: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = Color.White, shadowElevation = 2.dp, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(name)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(name, color = Navy, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (code.isNotBlank() && code != "null") Text(code, color = Muted2, style = MaterialTheme.typography.bodySmall)
            }
            if (editable) Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFEDEBFF)).bouncyClick(onClick = onRemove),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.Close, contentDescription = "Remove $name", tint = Lavender, modifier = Modifier.size(20.dp)) }
        }
    }
}

@Composable
private fun CandidateRow(w: JSONObject, busyAt: String?, modifier: Modifier, onAdd: () -> Unit) {
    PersonRow(w, modifier.graphicsLayer { alpha = if (busyAt == null) 1f else 0.6f }, onClick = null) {
        if (busyAt != null) Chip("At $busyAt", Muted2)
        else Box(
            Modifier.size(38.dp).shadow(3.dp, RoundedCornerShape(12.dp), ambientColor = Gold, spotColor = Gold).clip(RoundedCornerShape(12.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFFFFF4D6), Color(0xFFFFE3A0))))
                .border(1.5.dp, Color(0xFFE0A12A), RoundedCornerShape(12.dp))
                .bouncyClick(onClick = onAdd),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.Add, contentDescription = "Add ${staffLabel(w)}", tint = Navy) }
    }
}

@Composable
private fun PersonRow(w: JSONObject, modifier: Modifier, onClick: (() -> Unit)?, trailing: @Composable () -> Unit) {
    val name = staffLabel(w)
    Surface(shape = RoundedCornerShape(16.dp), color = Color.White, shadowElevation = 1.dp, modifier = modifier.fillMaxWidth().then(if (onClick != null) Modifier.bouncyClick(onClick = onClick) else Modifier)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(name)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(name, color = Navy, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(w.optString("employee_code").takeIf { it.isNotBlank() && it != "null" }, roleLabel(w.optString("role"))).filterNotNull().joinToString(" • "),
                    color = Muted2, style = MaterialTheme.typography.bodySmall
                )
            }
            trailing()
        }
    }
}

private val avatarGrads = listOf(
    listOf(Saffron, SaffronDeep), listOf(Color(0xFFE9BE5E), Color(0xFFB98222)),
    listOf(NavyMid, NavyDeep), listOf(Color(0xFF34B36B), Success), listOf(Color(0xFF8E7CF0), Lavender)
)

/** Round initials avatar; the colour is stable per name. */
@Composable
private fun Avatar(name: String) {
    val initials = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "?" }
    val grad = avatarGrads[(name.hashCode() and 0x7fffffff) % avatarGrads.size]
    Box(
        Modifier.size(46.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(Brush.linearGradient(grad)).border(2.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center
    ) { Text(initials, color = Color.White, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif) }
}

@Composable
private fun Chip(text: String, color: Color, solid: Boolean = false) {
    Surface(shape = RoundedCornerShape(50), color = if (solid) color else color.copy(alpha = 0.12f)) {
        Text(text, color = if (solid) Color.White else color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), maxLines = 1)
    }
}

// ---------------------------------------------------------------- data helpers (unchanged behaviour)

private fun staffLabel(s: JSONObject): String =
    s.optString("full_name").takeIf { it.isNotBlank() && it != "null" }
        ?: s.optString("display_name").takeIf { it.isNotBlank() && it != "null" }
        ?: s.optString("username")

private fun resolveMemberNames(shift: JSONObject?, memberIds: List<String>, staff: List<JSONObject>): List<String> {
    if (memberIds.isEmpty()) return emptyList()
    val fromApi = shift?.optJSONArray("member_names").toStringList()
    return memberIds.mapIndexed { i, id ->
        staff.firstOrNull { it.optString("id") == id }?.let(::staffLabel) ?: fromApi.getOrNull(i) ?: id.take(8)
    }
}

private fun patchLocalAllocation(
    session: LiveSession,
    locationId: String,
    locationName: String,
    businessDate: String,
    dayShift: DayShift,
    existing: JSONObject?,
    staffIds: List<String>,
    staffNames: List<String>
) {
    val startsAt = toIstIso(businessDate, dayShift.start) ?: return
    val endsAt = toIstIso(businessDate, dayShift.end) ?: return
    if (existing != null) {
        val id = existing.optString("id")
        session.shifts = session.shifts.map { row ->
            if (row.optString("id") != id) row
            else JSONObject(row.toString())
                .put("member_ids", JSONArray(staffIds))
                .put("member_names", JSONArray(staffNames))
                .put("member_usernames", JSONArray(staffNames))
        }
    } else if (staffIds.isNotEmpty()) {
        val temp = JSONObject()
            .put("id", "local-${UUID.randomUUID()}")
            .put("location_id", locationId)
            .put("location_name", locationName)
            .put("business_date", businessDate)
            .put("starts_at", startsAt)
            .put("ends_at", endsAt)
            .put("status", "scheduled")
            .put("member_ids", JSONArray(staffIds))
            .put("member_names", JSONArray(staffNames))
            .put("member_usernames", JSONArray(staffNames))
        session.shifts = listOf(temp) + session.shifts
    }
}

private suspend fun allocateStall(
    session: LiveSession,
    submit: suspend (String, JSONObject) -> JSONObject,
    locationId: String,
    businessDate: String,
    dayShift: DayShift,
    staffIds: List<String>
) {
    val startsAt = toIstIso(businessDate, dayShift.start) ?: return
    val endsAt = toIstIso(businessDate, dayShift.end) ?: return
    val result = submit(
        "/shifts/allocate",
        JSONObject()
            .put("requestId", UUID.randomUUID().toString())
            .put("locationId", locationId)
            .put("businessDate", businessDate)
            .put("startsAt", startsAt)
            .put("endsAt", endsAt)
            .put("staffIds", JSONArray(staffIds))
    )
    val shiftId = result.optString("shiftId").takeIf { it.isNotBlank() && it != "null" }
    val ids = result.optJSONArray("memberIds").toStringList().ifEmpty { staffIds }
    val names = result.optJSONArray("memberNames").toStringList()
        .ifEmpty { ids.map { id -> session.staff.firstOrNull { it.optString("id") == id }?.let(::staffLabel) ?: id } }
    // Replace any optimistic local row with the server's shift.
    val others = session.shifts.filterNot {
        it.optString("location_id") == locationId && businessDayIst(it) == businessDate && matchesDayShift(it, dayShift) &&
            (it.optString("id").startsWith("local-") || it.optString("id") == shiftId)
    }
    val existing = session.shifts.firstOrNull { it.optString("id") == shiftId }
    session.shifts = if (shiftId == null) others else listOf(
        JSONObject((existing ?: JSONObject()).toString())
            .put("id", shiftId)
            .put("location_id", locationId)
            .put("business_date", businessDate)
            .put("starts_at", existing?.optString("starts_at")?.takeIf { it.isNotBlank() } ?: startsAt)
            .put("ends_at", existing?.optString("ends_at")?.takeIf { it.isNotBlank() } ?: endsAt)
            .put("status", result.optString("status").takeIf { it.isNotBlank() && it != "null" } ?: "scheduled")
            .put("member_ids", JSONArray(ids))
            .put("member_names", JSONArray(names))
    ) + others
}

/**
 * PG `date` values often arrive as UTC midnights of the IST calendar day
 * (e.g. 2026-12-08 → 2026-12-07T18:30:00.000Z). Always resolve in Asia/Kolkata.
 */
private fun businessDayIst(shift: JSONObject): String = asBusinessDay(shift.optString("business_date"))

private fun asBusinessDay(raw: Any?): String {
    if (raw == null) return ""
    val s = raw.toString().trim()
    if (Regex("""^\d{4}-\d{2}-\d{2}$""").matches(s)) return s
    val zone = ZoneId.of("Asia/Kolkata")
    runCatching { return Instant.parse(s).atZone(zone).toLocalDate().toString() }
    runCatching { return java.time.OffsetDateTime.parse(s).atZoneSameInstant(zone).toLocalDate().toString() }
    runCatching {
        val normalized = s.replace(" ", "T").let {
            if (it.endsWith("Z") || Regex("""[+-]\d{2}:\d{2}$""").containsMatchIn(it)) it else it + "Z"
        }
        return Instant.parse(normalized).atZone(zone).toLocalDate().toString()
    }
    return if (s.length >= 10 && s[4] == '-' && s[7] == '-') s.take(10) else s
}

private fun matchesDayShift(shift: JSONObject, kind: DayShift): Boolean {
    val hour = istHour(shift.optString("starts_at"))
    if (hour < 0) return false
    return when (kind) {
        DayShift.Morning -> hour in 6..11
        DayShift.Evening -> hour in 12..17
    }
}

private fun istHour(iso: String): Int {
    val raw = iso.trim().replace(" ", "T")
    if (raw.isEmpty()) return -1
    val zone = ZoneId.of("Asia/Kolkata")
    return runCatching { java.time.OffsetDateTime.parse(raw).atZoneSameInstant(zone).hour }
        .recoverCatching { Instant.parse(raw).atZone(zone).hour }
        .getOrDefault(-1)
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
