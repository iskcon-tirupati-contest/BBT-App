package com.iskcon.bbt.ui.screens.admin

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Store
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.data.BbtRepository
import com.iskcon.bbt.ui.components.BookRowCard
import com.iskcon.bbt.ui.components.GlowButton
import com.iskcon.bbt.ui.components.HeroBackdrop
import com.iskcon.bbt.ui.components.SectionTitle
import com.iskcon.bbt.ui.components.StatTile
import com.iskcon.bbt.ui.components.TopBarBrand
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import com.iskcon.bbt.ui.theme.rupees
import kotlinx.coroutines.launch

private enum class AdminTab { Home, Stock, Transfers, Stalls }

@Composable
fun AdminShell(repo: BbtRepository, onLogout: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val tabs = AdminTab.entries

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar(containerColor = NavyDeep) {
                tabs.forEachIndexed { index, t ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = {
                            Icon(
                                when (t) {
                                    AdminTab.Home -> Icons.Outlined.Dashboard
                                    AdminTab.Stock -> Icons.Outlined.Inventory2
                                    AdminTab.Transfers -> Icons.Outlined.LocalShipping
                                    AdminTab.Stalls -> Icons.Outlined.Store
                                },
                                contentDescription = t.name,
                                tint = if (tab == index) Gold else Color.White.copy(alpha = 0.65f)
                            )
                        },
                        label = {
                            Text(t.name, color = if (tab == index) Gold else Color.White.copy(alpha = 0.65f))
                        }
                    )
                }
            }
        },
        floatingActionButton = {
            if (tabs[tab] == AdminTab.Stock) {
                FloatingActionButton(
                    onClick = {
                        repo.receiveToGodown("b1", 25)
                        scope.launch { snack.showSnackbar("Received 25 Bhagavad-gītā into godown") }
                    },
                    containerColor = Gold,
                    contentColor = NavyDeep
                ) { Text("+GRN") }
            }
        }
    ) { padding ->
        HeroBackdrop(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            AnimatedContent(targetState = tabs[tab], label = "adminTab") { current ->
                when (current) {
                    AdminTab.Home -> AdminHome(repo, onLogout)
                    AdminTab.Stock -> AdminStock(repo)
                    AdminTab.Transfers -> AdminTransfers(repo) {
                        scope.launch { snack.showSnackbar(it) }
                    }
                    AdminTab.Stalls -> AdminStalls(repo)
                }
            }
        }
    }
}

@Composable
private fun AdminHome(repo: BbtRepository, onLogout: () -> Unit) {
    val sales by repo.sales.collectAsState()
    val stock by repo.stock.collectAsState()
    val transfers by repo.transfers.collectAsState()
    val stats = remember(sales, stock, transfers) { repo.dashboardStats() }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TopBarBrand("Admin Console")
            Spacer(Modifier.height(8.dp))
            Text("Central overview", color = Color.White, style = MaterialTheme.typography.headlineLarge)
            Text(
                BbtRepository.DATA_MODE_LABEL,
                color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                StatTile("Godown books", "%,d".format(stats.godownBooks), Gold, Modifier.weight(1f))
                StatTile("Stall books", "%,d".format(stats.stallBooks), Saffron, Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                StatTile("Today sales", rupees(stats.todaySalesPaise), Success, Modifier.weight(1f))
                StatTile("Pending moves", stats.pendingTransfers.toString(), Gold, Modifier.weight(1f))
            }
        }
        item {
            SectionTitle("Quick actions", "Keep distribution flowing")
            GlowButton(
                text = "Dispatch 10 Gītā → Temple Counter",
                onClick = { repo.issueToStall("b1", "s1", 10) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            GlowButton(
                text = "Logout",
                onClick = {
                    repo.logout()
                    onLogout()
                },
                modifier = Modifier.fillMaxWidth(),
                container = Color.White.copy(alpha = 0.14f),
                contentColor = Color.White
            )
        }
        item {
            SectionTitle("Recent sales", "Local demo records · not synced")
        }
        if (sales.isEmpty()) {
            item {
                Text("No sales yet — open a stall POS and start seva distribution.", color = Color.White.copy(0.7f))
            }
        } else {
            items(sales.take(8), key = { it.id }) { sale ->
                BookRowCard(
                    title = "Sale · ${sale.paymentMode}",
                    meta = "${sale.lines.sumOf { it.qty }} books · stall ${sale.stallId}",
                    trailing = rupees(sale.totalPaise)
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun AdminStock(repo: BbtRepository) {
    val stock by repo.stock.collectAsState()
    val rows = remember(stock) { repo.stockFor("godown") }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            TopBarBrand("Godown Stock")
            SectionTitle("Central Godown", "Prototype GRN adds 25 units of the first catalogue book")
            Text(BbtRepository.DATA_MODE_LABEL, color = Saffron, style = MaterialTheme.typography.labelLarge)
        }
        items(rows, key = { it.first.id }) { (book, qty) ->
            BookRowCard(
                title = book.title,
                meta = "${book.language} · ${book.sku}",
                trailing = "%,d".format(qty)
            )
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun AdminTransfers(repo: BbtRepository, onMsg: (String) -> Unit) {
    val transfers by repo.transfers.collectAsState()
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            TopBarBrand("Transfers")
            SectionTitle("Movement board", "Dispatch · transit · full receipt")
            Text(BbtRepository.DATA_MODE_LABEL, color = Saffron, style = MaterialTheme.typography.labelLarge)
        }
        items(transfers, key = { it.id }) { t ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Text(t.bookTitle, color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${t.fromLocation} → ${t.toLocation} · dispatched ${t.qty} · received ${t.receivedQty}",
                    color = Color.White.copy(0.7f)
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t.status, color = Gold)
                    if (t.remainingQty > 0) {
                        GlowButton("Receive remaining ${t.remainingQty}", onClick = {
                            val received = repo.approveTransfer(t.id)
                            onMsg(if (received) "Receipt recorded for ${t.id}" else "Receipt rejected; verify remaining quantity")
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminStalls(repo: BbtRepository) {
    val stalls = remember { repo.stalls() }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            TopBarBrand("Stalls")
            SectionTitle("Field network", "Prototype catalogue currently contains 5 sample stalls")
            Text(BbtRepository.DATA_MODE_LABEL, color = Saffron, style = MaterialTheme.typography.labelLarge)
        }
        items(stalls, key = { it.id }) { s ->
            BookRowCard(
                title = s.name,
                meta = "${s.area} · ${s.volunteer}",
                trailing = if (s.isOnline) "Online" else "Offline"
            )
        }
    }
}
