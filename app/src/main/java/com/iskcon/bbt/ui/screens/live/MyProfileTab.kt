package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.abs

/*
 * My Profile: My Performance (earnings, sales, attendance), Books to Check (packs sent to the stall) and My Details.
 * The three pages swipe; each is built the first time it is seen and then kept, so typed details stay while looking around.
 */

/** One-shot hints for the My Profile page, from notifications and the top bar. */
object ProfileTabs {
    const val PERFORMANCE = 0
    const val BOOKS = 1
    const val DETAILS = 2
    var page by mutableIntStateOf(PERFORMANCE)
    /** Refresh was pressed: the pages that load their own figures ask again. */
    var reload by mutableIntStateOf(0)
    /** Typed details that are not saved yet. */
    var unsaved by mutableStateOf(false)
}

/** Small logo, the title, and refresh and log out at the right corner. */
@Composable
internal fun MyProfileHeader(session: LiveSession, onRefresh: () -> Unit, onLogout: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    val turn = remember { Animatable(0f) }
    LaunchedEffect(session.busy) { if (session.busy) while (true) { turn.snapTo(0f); turn.animateTo(360f, tween(800, easing = LinearEasing)) } else if (turn.value > 0f) { turn.animateTo(360f, tween(250)); turn.snapTo(0f) } }
    Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(NavyDeep, Navy))).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        BbtEmblem(Modifier.size(30.dp))
        Text("Your Profile", color = Color.White, fontSize = 21.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 10.dp))
        NotificationBell(session)
        IconButton(enabled = !session.busy, onClick = onRefresh) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = GoldSoft, modifier = Modifier.graphicsLayer { rotationZ = turn.value }) }
        IconButton(enabled = !session.busy, onClick = { asking = true }) { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Log out", tint = GoldSoft) }
    }
    if (asking) RoyalDialog("My Profile", "Log out?", { asking = false }, "Log out", onConfirm = { asking = false; onLogout() }, dismiss = "Stay") {
        Text("You need your WhatsApp code or password to come back in.", color = Navy)
        if (ProfileTabs.unsaved) Text("The details you typed are not saved yet.", color = Danger)
    }
}

@Composable
fun MyProfileTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onSelectStall: (String) -> Unit
) {
    val pager = rememberPagerState(initialPage = ProfileTabs.page) { 3 }
    val scope = rememberCoroutineScope()
    val packs = incomingChallans(session)
    LaunchedEffect(ProfileTabs.page) { if (pager.targetPage != ProfileTabs.page) pager.animateScrollToPage(ProfileTabs.page) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { ProfileTabs.page = it } }

    Column(Modifier.fillMaxSize().background(Ivory)) {
        ProfileTabStrip(pager.currentPage + pager.currentPageOffsetFraction, packs) { scope.launch { pager.animateScrollToPage(it) } }
        HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 2, key = { it }) { page ->
            var seen by remember { mutableStateOf(page == ProfileTabs.page) }
            if (page == pager.currentPage || page == pager.targetPage) seen = true
            Box(Modifier.fillMaxSize()) {
                if (seen) when (page) {
                    ProfileTabs.PERFORMANCE -> MyPerformance(session)
                    ProfileTabs.BOOKS -> BooksToCheck(session, run, submit, refreshAll, onSelectStall)
                    else -> MyProfileScreen(session, run, embedded = true) {}
                }
            }
        }
    }
}

/** The gold line slides with the finger. [at] is the page now, with a fraction while swiping. */
@Composable
private fun ProfileTabStrip(at: Float, packs: Int, onSelect: (Int) -> Unit) {
    val tabs = listOf(Icons.Filled.BarChart to "My Performance", Icons.Filled.Inventory2 to "Books to Check", Icons.Filled.Badge to "My Details")
    FixedLetters { BoxWithConstraints(Modifier.fillMaxWidth().background(Navy)) {
        val w = maxWidth / tabs.size
        Row {
            tabs.forEachIndexed { i, (icon, label) ->
                val near = (1f - abs(at - i)).coerceIn(0f, 1f)
                val color = lerp(Color.White.copy(alpha = 0.62f), Color.White, near)
                Column(
                    Modifier.weight(1f).selectable(selected = near > 0.5f, role = Role.Tab, onClick = { onSelect(i) }).padding(top = 8.dp, bottom = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box {
                        Icon(icon, contentDescription = null, tint = lerp(Color.White.copy(alpha = 0.62f), Gold, near), modifier = Modifier.size(22.dp).graphicsLayer { scaleX = 1f + 0.14f * near; scaleY = scaleX })
                        if (i == ProfileTabs.BOOKS && packs > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-5).dp).size(18.dp).clip(CircleShape).background(Saffron), contentAlignment = Alignment.Center) {
                            Text(if (packs > 9) "9+" else "$packs", color = Color.White, fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(label, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
        Box(Modifier.align(Alignment.BottomStart).offset(x = w * at + w * 0.22f).width(w * 0.56f).height(3.dp).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)).background(Gold))
    } }
}

/** Packs of books sent to the stall: count them and say yes, or report what is missing. */
@Composable
private fun BooksToCheck(session: LiveSession, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, refreshAll: suspend () -> Unit, onSelectStall: (String) -> Unit) {
    // Books may have been packed since the last refresh.
    LaunchedEffect(session.stallId, ProfileTabs.reload) { try { session.transfers = rows(request("/transfers", session.token)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { } }
    val packs = remember(session.transfers, session.stallId) { groupChallans(session.transfers).filter { it.first.optString("destination_id") == session.stallId && it.first.isNull("closed_at") } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (session.stallId.isEmpty() || session.stallLocations.size > 1) item(key = "stall") { StallPicker(session, onSelectStall) }
        if (session.stallId.isNotEmpty() && packs.isEmpty()) item(key = "none") {
            Column(Modifier.fillMaxWidth().padding(top = 64.dp, start = 20.dp, end = 20.dp).staggerIn(0), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(84.dp).clip(CircleShape).background(Success.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) { Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Success, modifier = Modifier.size(42.dp)) }
                Text("Nothing to check", color = Navy, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("When the godown sends books to ${session.locationName(session.stallId)}, count them here. They join your stock after that.", color = Muted2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        if (packs.isNotEmpty()) item(key = "title") {
            Text("${packs.size} ${if (packs.size == 1) "pack has" else "packs have"} come to ${session.locationName(session.stallId)}. Count the books, then approve.", color = Navy, fontWeight = FontWeight.SemiBold, modifier = Modifier.staggerIn(0))
        }
        itemsIndexed(packs, key = { _, c -> c.first.optString("id") }) { i, (header, lines) -> CheckChallanCard(session, header, lines, Modifier.staggerIn(i + 1).animateItem(), run, submit, refreshAll) }
    }
}

fun roleLabel(role: String): String = when (role) {
    "seller" -> "Seller"
    "stall_manager" -> "Stall in-charge"
    "allocation_manager" -> "Stall manager"
    "godown_manager" -> "Godown manager"
    "super_admin" -> "Admin"
    "auditor" -> "Auditor"
    "bbt_admin" -> "BBT admin"
    else -> role
}
