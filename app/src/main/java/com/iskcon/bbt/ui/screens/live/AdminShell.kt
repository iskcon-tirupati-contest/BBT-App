package com.iskcon.bbt.ui.screens.live

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.BbtAdminTheme
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import org.json.JSONObject

/** More's sections, in chip order. Books is first and is where More opens. */
private val moreTabList = listOf(AdminTab.Books, AdminTab.Purchases, AdminTab.Orders, AdminTab.Staff, AdminTab.Payroll, AdminTab.Stalls, AdminTab.Profile)
private val moreTabs = moreTabList.toSet()

private fun adminTitle(tab: AdminTab): String = when (tab) {
    AdminTab.Home -> "Dashboard"
    AdminTab.Stock -> "Inventory"
    AdminTab.Staff -> "Staff Directory"
    AdminTab.Shifts -> "Staff Allocation"
    AdminTab.Books -> "Books"
    AdminTab.Stalls -> "Stalls & places"
    AdminTab.Reports -> "Reports"
    AdminTab.Profile -> "Profile"
    AdminTab.Payroll -> "Payroll"
    AdminTab.Orders -> "Online"
    AdminTab.Purchases -> "Purchases"
}

private fun adminSubtitle(tab: AdminTab): String = when (tab) {
    AdminTab.Home -> "Overview"
    AdminTab.Stock -> "Stock, challans, counts and ledger"
    AdminTab.Staff -> "People who work with us"
    AdminTab.Shifts -> "Who works where"
    AdminTab.Books -> "Details, prices, barcodes and stock"
    AdminTab.Stalls -> "Godown, stalls and GPS pins"
    AdminTab.Reports -> "Sales, stock, cash and UPI"
    AdminTab.Profile -> "Your account"
    AdminTab.Payroll -> "Salary and incentive"
    AdminTab.Orders -> "Orders from the online book store"
    AdminTab.Purchases -> "Suppliers, orders and bills"
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun AdminShell(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    pending: PendingActions,
    onLogout: () -> Unit
) = BbtAdminTheme {
    val moreSelected = session.adminTab in moreTabs

    // A status line clears itself after a few seconds so it never eats list space for long.
    LaunchedEffect(session.message) {
        if (session.message.isNotEmpty()) { delay(5000); session.message = "" }
    }
    // Tell the admin within a minute, on any screen, when a stall closes or a seller raises a ticket.
    LaunchedEffect(session.token) {
        fun keys(o: JSONObject?) = o?.optJSONArray("pending").toObjectList().map { it.optString("id") + it.optLong("revision") } +
            o?.optJSONArray("tickets").toObjectList().filter { it.optString("status") == "open" }.map { it.optString("id") }
        while (session.token.isNotEmpty()) {
            delay(60_000)
            // Not while a request runs or a pack is being edited.
            if (session.busy || session.adminFullScreen) continue
            runCatching { rows(request("/registrations", session.token)) }.getOrNull()?.let { list ->
                val known = session.registrations.map { it.optString("id") }.toSet()
                session.registrations = list
                list.firstOrNull { it.optString("id") !in known }?.let { session.message = "New staff registration: ${it.optString("full_name")}. See Staff, Pending approvals" }
            }
            runCatching { rows(request("/extensions?status=pending", session.token)) }.getOrNull()?.let { list ->
                val known = session.extensions.map { it.optString("id") }.toSet()
                session.extensions = list
                list.firstOrNull { it.optString("id") !in known }?.let { session.message = "${it.optString("staffName")} asks for more time. See Allocate" }
            }
            val fresh = runCatching { JSONObject(request("/restocks", session.token)) }.getOrNull() ?: continue
            val had = session.restock?.let { keys(it).toSet() }
            session.restock = fresh
            if (had == null || keys(fresh).all { it in had }) continue
            val stall = fresh.optJSONArray("pending").toObjectList().firstOrNull { it.optString("id") + it.optLong("revision") !in had }
            session.message = if (stall != null) "${stall.optString("locationName")} closed: books to pack are in Allocate, Restock" else "New ticket from a stall: see Allocate, Restock"
        }
    }
    // Back never leaves the app from an inner screen: it returns to Home. On Home, press back twice to exit.
    // (Screens with their own detail views register a later BackHandler, which wins while they are open.)
    BackHandler(enabled = session.adminTab != AdminTab.Home && !session.adminFullScreen) { session.adminTab = AdminTab.Home }
    var exitArmed by remember { mutableStateOf(false) }
    BackHandler(enabled = session.adminTab == AdminTab.Home && !exitArmed) { exitArmed = true; session.message = "Press back again to exit" }
    LaunchedEffect(exitArmed) { if (exitArmed) { delay(2000); exitArmed = false } }
    // Direction of the last move between More sections (1 = to the right), for the page-turn transition.
    var moreDir by remember { mutableStateOf(1) }
    // Leaving the Allocate tab always brings the bar back.
    LaunchedEffect(session.adminTab) { if (session.adminTab != AdminTab.Shifts) session.adminFullScreen = false }

    Scaffold(
        modifier = Modifier.fillMaxSize().background(Ivory).statusBarsPadding().imePadding(),
        containerColor = Ivory,
        bottomBar = {
            AnimatedVisibility(
                !session.adminFullScreen,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut()
            ) {
                AdminNavBar(
                    selectedIndex = when {
                        session.adminTab == AdminTab.Home -> 0
                        session.adminTab == AdminTab.Stock -> 1
                        session.adminTab == AdminTab.Shifts -> 2
                        session.adminTab == AdminTab.Reports -> 3
                        else -> 4
                    },
                    waiting = session.restockList("pending").size + session.openTickets.size + session.extensions.size,
                    joining = session.registrations.size,
                    onSelect = { i ->
                        session.adminTab = when (i) {
                            0 -> AdminTab.Home
                            1 -> AdminTab.Stock
                            2 -> AdminTab.Shifts
                            3 -> AdminTab.Reports
                            else -> if (moreSelected) session.adminTab else AdminTab.Books
                        }
                    }
                )
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).then(if (session.adminFullScreen) Modifier.navigationBarsPadding() else Modifier)) {
            // More's sections have no title bar: their chips are pinned at the very top and the content scrolls under them.
            AnimatedVisibility(
                session.adminTab !in setOf(AdminTab.Home, AdminTab.Shifts) && !moreSelected,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                AdminTopBar(adminTitle(session.adminTab), adminSubtitle(session.adminTab), !session.busy, onBack = { session.adminTab = AdminTab.Home }, onLogout = onLogout,
                    onRefresh = if (session.adminTab == AdminTab.Stock) ({ run { refreshAll() } }) else null)
            }
            if (moreSelected) MoreTabsBar(session.adminTab, session.registrations.size) { t ->
                moreDir = if (moreTabList.indexOf(t) >= moreTabList.indexOf(session.adminTab)) 1 else -1
                session.adminTab = t
            }
            PendingBanner(session, pending)
            if (session.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold, trackColor = GoldSoft.copy(alpha = 0.4f))
            AnimatedContent(
                targetState = session.adminTab,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    if (initialState in moreTabs && targetState in moreTabs) moreTransition(moreDir) else slideByOrder()
                },
                label = "adminTab"
            ) { tab ->
                // Between More sections the page also turns a little in 3D, like a leaf of a book.
                val turn by transition.animateFloat(transitionSpec = { tween(420, easing = FastOutSlowInEasing) }, label = "turn") { s ->
                    when (s) {
                        EnterExitState.PreEnter -> 14f * moreDir
                        EnterExitState.Visible -> 0f
                        EnterExitState.PostExit -> -10f * moreDir
                    }
                }
                Box(Modifier.fillMaxSize().graphicsLayer {
                    if (tab in moreTabs) { rotationY = turn; cameraDistance = 18f * density }
                }) {
                when (tab) {
                    AdminTab.Home -> AdminHomeTab(
                        session = session,
                        onRefresh = { run { refreshAll() } },
                        onLogout = onLogout,
                        onOpen = { session.adminTab = it }
                    )
                    AdminTab.Stock -> InventoryWorkspace(session = session, run = run, submit = submit, refreshAll = refreshAll)
                    AdminTab.Staff -> AdminStaffTab(session = session, run = run, submit = submit, refreshAll = refreshAll)
                    AdminTab.Shifts -> AdminShiftsTab(
                        session = session,
                        run = run,
                        submit = submit,
                        refreshAll = refreshAll,
                        onLogout = onLogout
                    )
                    AdminTab.Books -> AdminBooksTab(session = session, run = run, submit = submit, refreshAll = refreshAll)
                    AdminTab.Stalls -> AdminStallsTab(session = session, run = run, submit = submit, refreshAll = refreshAll)
                    AdminTab.Reports -> AdminReportsTab(session = session, run = run, submit = submit, refreshAll = refreshAll)
                    AdminTab.Payroll -> AdminPayrollTab(session = session, run = run, submit = submit)
                    AdminTab.Orders -> AdminOnlineOrdersTab(session = session, run = run, submit = submit)
                    AdminTab.Purchases -> PurchasingWorkspace(session = session, run = run, submit = submit)
                    AdminTab.Profile -> AdminProfileTab(session = session, onRefresh = { run { refreshAll() } }, onLogout = onLogout)
                }
                }
            }
            AnimatedVisibility(session.message.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Surface(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(14.dp), color = NavyDeep, shadowElevation = 6.dp
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Gold))
                        Text(session.message, color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp))
                    }
                }
            }
        }
    }
}

/** More's own transition: the new section glides in from its side, slightly zoomed, while the old one recedes. */
private fun AnimatedContentTransitionScope<AdminTab>.moreTransition(dir: Int): ContentTransform =
    (slideInHorizontally(tween(420, easing = FastOutSlowInEasing)) { w -> dir * w / 3 } +
        scaleIn(tween(420, easing = FastOutSlowInEasing), initialScale = 0.94f) + fadeIn(tween(320, delayMillis = 60))) togetherWith
        (slideOutHorizontally(tween(380, easing = FastOutSlowInEasing)) { w -> -dir * w / 6 } +
            scaleOut(tween(380), targetScale = 0.96f) + fadeOut(tween(220)))

/**
 * More's pinned tab bar: serif labels; the chosen tab is a navy jewel with a gold rim and a lotus dot
 * that springs up, and the bar scrolls itself so the chosen tab stays in view.
 */
@Composable
private fun MoreTabsBar(selected: AdminTab, joining: Int, onSelect: (AdminTab) -> Unit) {
    val listState = rememberLazyListState()
    LaunchedEffect(selected) {
        val i = moreTabList.indexOf(selected)
        if (i >= 0) listState.animateScrollToItem((i - 1).coerceAtLeast(0))
    }
    Surface(color = Color.White, shadowElevation = 4.dp) {
        Column {
            LazyRow(
                state = listState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(moreTabList, key = { it.name }) { t -> MoreTabChip(adminTitle(t).substringBefore(" &").removeSuffix(" Directory") + if (t == AdminTab.Staff && joining > 0) " ($joining)" else "", t == selected) { onSelect(t) } }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Gold.copy(alpha = 0.7f), Color.Transparent))))
        }
    }
}

@Composable
private fun MoreTabChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (selected) 1.06f else 1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow), label = "tabScale")
    val fg by animateColorAsState(if (selected) GoldSoft else Navy, tween(260), label = "tabFg")
    val dot by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.5f), label = "tabDot")
    Box(
        Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (selected) Modifier.shadow(6.dp, RoundedCornerShape(50), ambientColor = NavyDeep, spotColor = NavyDeep) else Modifier)
            .clip(RoundedCornerShape(50))
            .background(if (selected) Brush.linearGradient(listOf(NavyDeep, Navy)) else Brush.linearGradient(listOf(Color.White, Color.White)))
            .border(if (selected) 1.2.dp else 0.8.dp, if (selected) Gold else Gold.copy(alpha = 0.45f), RoundedCornerShape(50))
            .bouncyClick(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (dot > 0.01f) Box(Modifier.padding(end = 6.dp).size(6.dp * dot).clip(CircleShape).background(Gold))
            Text(text, color = fg, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Serif, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold)
        }
    }
}

/** Navy bar for inner admin screens: back to Home, serif title with a short subtitle, logout. */
@Composable
private fun AdminTopBar(title: String, subtitle: String, enabled: Boolean, onBack: () -> Unit, onLogout: () -> Unit, onRefresh: (() -> Unit)? = null) {
    Box(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(NavyDeep, Navy, NavyDeep)))) {
        // In a box of its own, so the drawing does not make the bar taller than its text.
        Box(Modifier.matchParentSize().clipToBounds()) { RotatingMandala(Modifier.align(Alignment.CenterEnd).offset(x = 40.dp).requiredSize(120.dp), alpha = 0.10f) }
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Home", tint = GoldSoft, modifier = Modifier.size(20.dp))
                    }
                }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(subtitle, color = GoldSoft, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
                if (onRefresh != null) IconButton(enabled = enabled, onClick = onRefresh) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = GoldSoft) }
                else BbtEmblem(Modifier.size(24.dp))
                IconButton(enabled = enabled, onClick = onLogout) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Logout", tint = GoldSoft)
                }
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Gold, Color.Transparent))))
        }
    }
}

/** Navy pill chip with gold text when selected. */
@Composable
fun AdminChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) Navy else Color.White, tween(220), label = "chipBg")
    val fg by animateColorAsState(if (selected) GoldSoft else Navy, tween(220), label = "chipFg")
    Surface(
        Modifier.bouncyClick(onClick = onClick),
        shape = RoundedCornerShape(50), color = bg,
        border = if (selected) null else androidx.compose.foundation.BorderStroke(0.8.dp, Gold.copy(alpha = 0.5f)),
        shadowElevation = if (selected) 3.dp else 0.dp
    ) {
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
    }
}

private data class AdminNavItem(val icon: ImageVector, val label: String)

private val adminNavItems = listOf(
    AdminNavItem(Icons.Filled.Dashboard, "Home"),
    AdminNavItem(Icons.Filled.Inventory, "Inventory"),
    AdminNavItem(Icons.Filled.Groups, "Allocate"),
    AdminNavItem(Icons.Filled.Assessment, "Reports"),
    AdminNavItem(Icons.Filled.MoreHoriz, "More")
)
private const val CENTER = 2

/**
 * Edge-to-edge navy bar with rounded top corners. Allocate is a raised gold disc in the middle
 * (ringed in the page colour, so it looks cut into the bar); a gold dash slides under the other items.
 */
@Composable
private fun AdminNavBar(selectedIndex: Int, waiting: Int, joining: Int, onSelect: (Int) -> Unit) {
    val lift = 26.dp
    Box(Modifier.fillMaxWidth()) {
        Surface(
            Modifier.fillMaxWidth().padding(top = lift),
            color = NavyDeep,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            shadowElevation = 16.dp
        ) {
            Column(Modifier.navigationBarsPadding()) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Gold.copy(alpha = 0.6f), Color.Transparent))))
                BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp)) {
                    val slot = maxWidth / adminNavItems.size
                    val x by animateDpAsState(slot * selectedIndex, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow), label = "dash")
                    val dashAlpha by animateFloatAsState(if (selectedIndex == CENTER) 0f else 1f, tween(200), label = "dashAlpha")
                    Box(
                        Modifier.offset(x = x + slot / 2 - 14.dp, y = 56.dp).width(28.dp).height(3.dp)
                            .graphicsLayer { alpha = dashAlpha }
                            .clip(RoundedCornerShape(50)).background(Gold)
                    )
                    Row(Modifier.fillMaxSize()) {
                        adminNavItems.forEachIndexed { i, item ->
                            if (i == CENTER) { Box(Modifier.weight(1f)); return@forEachIndexed }
                            val selected = i == selectedIndex
                            val tint by animateColorAsState(if (selected) Gold else Color.White.copy(alpha = 0.78f), tween(220), label = "navTint")
                            val scale by animateFloatAsState(if (selected) 1.12f else 1f, spring(dampingRatio = 0.5f), label = "navScale")
                            Column(
                                Modifier.weight(1f).fillMaxHeight().bouncyClick { onSelect(i) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Box {
                                    Icon(item.icon, contentDescription = item.label, tint = tint, modifier = Modifier.size(24.dp).graphicsLayer { scaleX = scale; scaleY = scale })
                                    if (joining > 0 && item === adminNavItems.last()) Box(
                                        Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-5).dp).size(17.dp).clip(CircleShape).background(com.iskcon.bbt.ui.theme.Danger), contentAlignment = Alignment.Center
                                    ) { Text("$joining", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
                                }
                                Text(item.label, color = tint, style = MaterialTheme.typography.labelSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        CenterAllocate(selectedIndex == CENTER, waiting, Modifier.align(Alignment.TopCenter)) { onSelect(CENTER) }
    }
}

@Composable
private fun CenterAllocate(selected: Boolean, waiting: Int, modifier: Modifier, onClick: () -> Unit) {
    val glow by rememberInfiniteTransition(label = "glow").animateFloat(
        0.25f, 0.6f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "glowA"
    )
    val scale by animateFloatAsState(if (selected) 1.06f else 1f, spring(dampingRatio = 0.5f), label = "discScale")
    Box(modifier.size(84.dp).graphicsLayer { scaleX = scale; scaleY = scale }, contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.size(84.dp).clip(CircleShape).background(Gold.copy(alpha = glow * 0.45f)))
        Box(
            Modifier.size(74.dp).shadow(12.dp, CircleShape, ambientColor = Gold, spotColor = Gold)
                .clip(CircleShape).background(Ivory).padding(5.dp)
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(Color(0xFFFFD976), Color(0xFFF5B83D), Color(0xFFE09A1F))))
                .bouncyClick(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.Groups, contentDescription = "Allocate", tint = NavyDeep, modifier = Modifier.size(26.dp))
                Text("Allocate", color = NavyDeep, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        if (waiting > 0) Box(
            Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp).clip(CircleShape).background(com.iskcon.bbt.ui.theme.Danger),
            contentAlignment = Alignment.Center
        ) { Text("$waiting", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
    }
}
