package com.iskcon.bbt.ui.screens.seller

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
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
import androidx.compose.material.icons.outlined.Inventory
import androidx.compose.material.icons.outlined.PointOfSale
import androidx.compose.material.icons.outlined.Summarize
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.data.BbtRepository
import com.iskcon.bbt.ui.components.BookRowCard
import com.iskcon.bbt.ui.components.Chip
import com.iskcon.bbt.ui.components.EmptyHint
import com.iskcon.bbt.ui.components.GlowButton
import com.iskcon.bbt.ui.components.HeroBackdrop
import com.iskcon.bbt.ui.components.SectionTitle
import com.iskcon.bbt.ui.components.TopBarBrand
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import com.iskcon.bbt.ui.theme.rupees
import kotlinx.coroutines.launch

private enum class SellerTab { POS, Stock, Close }

@Composable
fun SellerShell(repo: BbtRepository, onLogout: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val tabs = SellerTab.entries
    val stallId by repo.activeStallId.collectAsState()
    val stallName = remember(stallId) { repo.stalls().find { it.id == stallId }?.name ?: "Stall" }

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
                                    SellerTab.POS -> Icons.Outlined.PointOfSale
                                    SellerTab.Stock -> Icons.Outlined.Inventory
                                    SellerTab.Close -> Icons.Outlined.Summarize
                                },
                                null,
                                tint = if (tab == index) Gold else Color.White.copy(0.65f)
                            )
                        },
                        label = { Text(t.name, color = if (tab == index) Gold else Color.White.copy(0.65f)) }
                    )
                }
            }
        }
    ) { padding ->
        HeroBackdrop(Modifier.fillMaxSize().padding(padding)) {
            AnimatedContent(tabs[tab], label = "sellerTab") { current ->
                when (current) {
                    SellerTab.POS -> SellerPos(repo, stallName, onLogout) { msg ->
                        scope.launch { snack.showSnackbar(msg) }
                    }
                    SellerTab.Stock -> SellerStock(repo, stallId)
                    SellerTab.Close -> SellerDayClose(repo, stallId)
                }
            }
        }
    }
}

@Composable
private fun SellerPos(
    repo: BbtRepository,
    stallName: String,
    onLogout: () -> Unit,
    onMsg: (String) -> Unit
) {
    val cart by repo.cart.collectAsState()
    val catalog by repo.catalogState.collectAsState()
    val scope = rememberCoroutineScope()
    var filter by remember { mutableIntStateOf(0) }
    val filters = listOf("All", "Scripture", "Intro", "Philosophy", "Līlā")
    val filtered = catalog.filter { filter == 0 || it.category == filters[filter] }
    val total = cart.sumOf { it.lineTotalPaise }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            TopBarBrand("Stall POS")
            Text(stallName, color = Gold, style = MaterialTheme.typography.headlineMedium)
            Text(BbtRepository.DATA_MODE_LABEL, color = Saffron, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                filters.forEachIndexed { i, f -> Chip(f, selected = filter == i, onClick = { filter = i }) }
            }
        }
        items(filtered, key = { it.id }) { book ->
            BookRowCard(
                title = book.title,
                meta = "${book.language} · ${book.category} · stock ${repo.availableQty(repo.activeStallId.value, book.id)}",
                trailing = rupees(book.pricePaise),
                onClick = {
                    if (repo.addToCart(book.id)) onMsg("Added ${book.title}")
                    else onMsg("Not enough stock for ${book.title}")
                }
            )
        }
        item {
            Column(
                Modifier.fillMaxWidth().animateContentSize()
                    .background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(20.dp))
                    .padding(16.dp)
            ) {
                SectionTitle("Cart", if (cart.isEmpty()) "Tap a book to add" else "${cart.sumOf { it.qty }} items")
                if (cart.isEmpty()) {
                    EmptyHint("Cart is empty")
                } else {
                    cart.forEach { line ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(line.book.title, color = Color.White, style = MaterialTheme.typography.titleMedium)
                                Text(rupees(line.lineTotalPaise), color = Gold)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                GlowButton("−", onClick = { repo.changeCartQty(line.book.id, line.qty - 1) }, container = Color.White.copy(0.15f), contentColor = Color.White)
                                Text("${line.qty}", color = Color.White, fontWeight = FontWeight.Bold)
                                GlowButton("+", onClick = {
                                    if (!repo.changeCartQty(line.book.id, line.qty + 1)) onMsg("No more stock available")
                                })
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Total ${rupees(total)}", color = Gold, style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlowButton(
                            "Cash",
                            onClick = {
                                scope.launch {
                                    val sale = repo.checkout("CASH")
                                    if (sale != null) onMsg("Sale saved on this device · ${rupees(sale.totalPaise)}")
                                    else onMsg("Sale could not be saved; check stock and try again")
                                }
                            },
                            modifier = Modifier.weight(1f),
                            container = Success,
                            contentColor = Color.White
                        )
                        GlowButton(
                            "UPI",
                            onClick = {
                                scope.launch {
                                    val sale = repo.checkout("UPI")
                                    if (sale != null) onMsg("UPI mode saved on this device · ${rupees(sale.totalPaise)}")
                                    else onMsg("Sale could not be saved; check stock and try again")
                                }
                            },
                            modifier = Modifier.weight(1f),
                            container = Saffron,
                            contentColor = Color.White
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    GlowButton("Clear cart", onClick = { repo.clearCart() }, modifier = Modifier.fillMaxWidth(), container = Color.White.copy(0.12f), contentColor = Color.White)
                }
            }
        }
        item {
            GlowButton(
                "Logout",
                onClick = {
                    repo.logout()
                    onLogout()
                },
                modifier = Modifier.fillMaxWidth(),
                container = Color.White.copy(0.12f),
                contentColor = Color.White
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SellerStock(repo: BbtRepository, stallId: String) {
    val stock by repo.stock.collectAsState()
    val rows = remember(stock, stallId) { repo.stockFor(stallId) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            TopBarBrand("My Stock")
            SectionTitle("On-hand at this stall", "Quantities update after saved sales and receipts")
            Text(BbtRepository.DATA_MODE_LABEL, color = Saffron, style = MaterialTheme.typography.labelLarge)
        }
        items(rows.filter { it.second > 0 }, key = { it.first.id }) { (book, qty) ->
            BookRowCard(book.title, "${book.language} · ${book.sku}", "%,d".format(qty))
        }
    }
}

@Composable
private fun SellerDayClose(repo: BbtRepository, stallId: String) {
    val sales by repo.sales.collectAsState()
    val mine = sales.filter { it.stallId == stallId }
    val cash = mine.filter { it.paymentMode == "CASH" }.sumOf { it.totalPaise }
    val upi = mine.filter { it.paymentMode == "UPI" }.sumOf { it.totalPaise }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            TopBarBrand("Day Close")
            SectionTitle("Settlement preview", "Device-saved totals only — not submitted or reconciled")
            Column(
                Modifier.fillMaxWidth().background(Color.White.copy(0.1f), RoundedCornerShape(18.dp)).padding(16.dp)
            ) {
                Text("Cash recorded: ${rupees(cash)}", color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text("UPI mode recorded: ${rupees(upi)}", color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text("Bills: ${mine.size}", color = Gold)
                Spacer(Modifier.height(12.dp))
                EmptyHint("Day-close submission, declared cash/UPI and reconciliation are part of the next workflow milestone.")
            }
        }
        items(mine, key = { it.id }) { sale ->
            BookRowCard(
                "Bill ${sale.id.take(8)}",
                "${sale.paymentMode} · ${sale.lines.sumOf { it.qty }} books",
                rupees(sale.totalPaise)
            )
        }
    }
}
