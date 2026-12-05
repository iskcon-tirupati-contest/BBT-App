package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

private val moreTabs = setOf(AdminTab.Books, AdminTab.Stalls, AdminTab.Reports, AdminTab.Profile)

@Composable
fun AdminShell(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onLogout: () -> Unit
) {
    val moreSelected = session.adminTab in moreTabs

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = session.adminTab == AdminTab.Home,
                    onClick = { session.adminTab = AdminTab.Home },
                    icon = { Icon(Icons.Filled.Home, contentDescription = "Home") },
                    label = { Text("Home") }
                )
                NavigationBarItem(
                    selected = session.adminTab == AdminTab.Stock,
                    onClick = { session.adminTab = AdminTab.Stock },
                    icon = { Icon(Icons.Filled.Inventory, contentDescription = "Inventory") },
                    label = { Text("Inventory") }
                )
                NavigationBarItem(
                    selected = session.adminTab == AdminTab.Staff,
                    onClick = { session.adminTab = AdminTab.Staff },
                    icon = { Icon(Icons.Filled.Groups, contentDescription = "Staff") },
                    label = { Text("Staff") }
                )
                NavigationBarItem(
                    selected = session.adminTab == AdminTab.Shifts,
                    onClick = { session.adminTab = AdminTab.Shifts },
                    icon = { Icon(Icons.Filled.Schedule, contentDescription = "Shifts") },
                    label = { Text("Shifts") }
                )
                NavigationBarItem(
                    selected = moreSelected,
                    onClick = {
                        if (!moreSelected) session.adminTab = AdminTab.Books
                    },
                    icon = { Icon(Icons.Filled.MoreHoriz, contentDescription = "More") },
                    label = { Text("More") }
                )
            }
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    session.username.ifBlank { "Admin" },
                    style = MaterialTheme.typography.titleMedium
                )
                OutlinedButton(enabled = !session.busy, onClick = onLogout) { Text("Logout") }
            }
            if (session.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (moreSelected) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = session.adminTab == AdminTab.Books,
                        onClick = { session.adminTab = AdminTab.Books },
                        label = { Text("Books") }
                    )
                    FilterChip(
                        selected = session.adminTab == AdminTab.Stalls,
                        onClick = { session.adminTab = AdminTab.Stalls },
                        label = { Text("Stalls") }
                    )
                    FilterChip(
                        selected = session.adminTab == AdminTab.Reports,
                        onClick = { session.adminTab = AdminTab.Reports },
                        label = { Text("Reports") }
                    )
                    FilterChip(
                        selected = session.adminTab == AdminTab.Profile,
                        onClick = { session.adminTab = AdminTab.Profile },
                        label = { Text("Profile") }
                    )
                }
            }
            when (session.adminTab) {
                AdminTab.Home -> AdminHomeTab(
                    session = session,
                    onRefresh = { run { refreshAll() } },
                    onLogout = onLogout,
                    onOpenStalls = { session.adminTab = AdminTab.Stalls },
                    onOpenStaff = { session.adminTab = AdminTab.Staff },
                    onOpenShifts = { session.adminTab = AdminTab.Shifts },
                    onOpenBooks = { session.adminTab = AdminTab.Books }
                )
                AdminTab.Stock -> InventoryWorkspace(
                    session = session,
                    run = run,
                    submit = submit,
                    refreshAll = refreshAll
                )
                AdminTab.Staff -> AdminStaffTab(
                    session = session,
                    run = run,
                    submit = submit,
                    refreshAll = refreshAll
                )
                AdminTab.Shifts -> AdminShiftsTab(
                    session = session,
                    run = run,
                    submit = submit,
                    refreshAll = refreshAll
                )
                AdminTab.Books -> AdminBooksTab(
                    session = session,
                    run = run,
                    submit = submit,
                    refreshAll = refreshAll
                )
                AdminTab.Stalls -> AdminStallsTab(
                    session = session,
                    run = run,
                    submit = submit,
                    refreshAll = refreshAll
                )
                AdminTab.Reports -> AdminReportsTab(session = session, run = run)
                AdminTab.Profile -> AdminProfileTab(
                    session = session,
                    onRefresh = { run { refreshAll() } },
                    onLogout = onLogout
                )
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
