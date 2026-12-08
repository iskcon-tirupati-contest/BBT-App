package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.material.icons.filled.Schedule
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

private val moreTabs = setOf(AdminTab.Books, AdminTab.Stalls, AdminTab.Reports, AdminTab.Profile)

private fun adminTitle(tab: AdminTab): String = when (tab) {
    AdminTab.Home -> "Dashboard"
    AdminTab.Stock -> "Inventory"
    AdminTab.Staff -> "Staff"
    AdminTab.Shifts -> "Staff Allocation"
    AdminTab.Books -> "Books & prices"
    AdminTab.Stalls -> "Stalls & QR codes"
    AdminTab.Reports -> "Reports"
    AdminTab.Profile -> "Profile"
}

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

    Scaffold(
        modifier = Modifier.fillMaxSize().background(Ivory).statusBarsPadding().navigationBarsPadding().imePadding(),
        containerColor = Ivory,
        bottomBar = {
            AdminNavBar(
                selectedIndex = when {
                    session.adminTab == AdminTab.Home -> 0
                    session.adminTab == AdminTab.Stock -> 1
                    session.adminTab == AdminTab.Staff -> 2
                    session.adminTab == AdminTab.Shifts -> 3
                    else -> 4
                },
                onSelect = { i ->
                    session.adminTab = when (i) {
                        0 -> AdminTab.Home
                        1 -> AdminTab.Stock
                        2 -> AdminTab.Staff
                        3 -> AdminTab.Shifts
                        else -> if (moreSelected) session.adminTab else AdminTab.Reports
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            AnimatedVisibility(
                session.adminTab != AdminTab.Home && session.adminTab != AdminTab.Shifts,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                AdminTopBar(adminTitle(session.adminTab), session.displayName.ifBlank { session.username }, !session.busy, onLogout)
            }
            PendingBanner(session, pending)
            if (session.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold, trackColor = GoldSoft.copy(alpha = 0.4f))
            AnimatedVisibility(moreSelected, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(AdminTab.Reports, AdminTab.Books, AdminTab.Stalls, AdminTab.Profile).forEach { t ->
                        AdminChip(adminTitle(t).substringBefore(" &"), session.adminTab == t) { session.adminTab = t }
                    }
                }
            }
            AnimatedContent(
                targetState = session.adminTab,
                modifier = Modifier.weight(1f),
                transitionSpec = { slideByOrder() },
                label = "adminTab"
            ) { tab ->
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
                    AdminTab.Reports -> AdminReportsTab(session = session, run = run)
                    AdminTab.Profile -> AdminProfileTab(session = session, onRefresh = { run { refreshAll() } }, onLogout = onLogout)
                }
            }
            if (session.message.isNotEmpty()) {
                Text(
                    session.message,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Slim navy bar for inner admin screens: lotus, screen title, admin name, logout. */
@Composable
private fun AdminTopBar(title: String, name: String, enabled: Boolean, onLogout: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(NavyDeep, Navy)))) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LotusEmblem(Modifier.size(28.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text("Admin • $name", color = GoldSoft, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(enabled = enabled, onClick = onLogout) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Logout", tint = GoldSoft)
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Gold, Color.Transparent))))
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
    AdminNavItem(Icons.Filled.Groups, "Staff"),
    AdminNavItem(Icons.Filled.Schedule, "Allocate"),
    AdminNavItem(Icons.Filled.MoreHoriz, "More")
)

/** Navy bottom bar; a gold pill slides under the selected item with a spring. */
@Composable
private fun AdminNavBar(selectedIndex: Int, onSelect: (Int) -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        color = NavyDeep, shape = RoundedCornerShape(24.dp), shadowElevation = 14.dp
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp)) {
            val slot = maxWidth / adminNavItems.size
            val x by animateDpAsState(
                slot * selectedIndex,
                spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
                label = "pill"
            )
            Box(
                Modifier.offset(x = x + 8.dp, y = 8.dp).width(slot - 16.dp).height(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFFE9BE5E), Gold)))
            )
            Row(Modifier.fillMaxSize()) {
                adminNavItems.forEachIndexed { i, item ->
                    val selected = i == selectedIndex
                    val tint by animateColorAsState(if (selected) NavyDeep else GoldSoft.copy(alpha = 0.75f), tween(220), label = "navTint")
                    Column(
                        Modifier.weight(1f).fillMaxHeight().bouncyClick { onSelect(i) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(item.icon, contentDescription = item.label, tint = tint, modifier = Modifier.size(22.dp))
                        Text(item.label, color = tint, style = MaterialTheme.typography.labelSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                    }
                }
            }
        }
    }
}
