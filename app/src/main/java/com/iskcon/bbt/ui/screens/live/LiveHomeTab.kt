package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.SaffronSoft
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONObject

/** Seller home: stall + shift card, today's figures, big menu cards, and the person's own details with logout. */
@Composable
fun HomeTab(
    session: LiveSession,
    onSelectStall: (String) -> Unit,
    onGo: (LiveTab) -> Unit,
    onGoReports: (ReportsSection) -> Unit,
    onLogout: () -> Unit
) {
    val dash = session.dashboard
    val estimate = session.incentiveEstimate

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        StallCard(session)
        if (session.stallLocations.size > 1 || session.stallId.isEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                session.stallLocations.forEach { loc ->
                    val id = loc.optString("id")
                    RoyalChip(loc.optString("name"), session.stallId == id) { onSelectStall(id) }
                }
            }
        }
        if (session.stallLocations.isEmpty()) Muted("No stalls assigned. Ask the admin.")

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("Today's Sales", formatRupees(dashLong(dash, "todayStallSalesPaise")), Icons.Filled.BarChart, Success, Modifier.weight(1f))
            StatTile("Books Sold", dashInt(dash, "todayBooksDistributed").toString(), Icons.AutoMirrored.Filled.MenuBook, SaffronDeep, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconMetricCard("My sales", formatRupees(dashLong(dash, "personalSalesTodayPaise")), Icons.Filled.ShoppingBag, gold = false, modifier = Modifier.weight(1f))
            IconMetricCard(
                "Incentive",
                formatRupees(
                    dashLong(estimate, "estimatedIncentivePaise").takeIf { it > 0 }
                        ?: dashLong(dash, "estimatedIncentivePaise", "finalIncentivePaise")
                ),
                Icons.Filled.CardGiftcard, gold = true, modifier = Modifier.weight(1f)
            )
        }

        NavCard(Icons.Filled.ShoppingCart, "Sell Books", "Create a new sale") { onGo(LiveTab.Sell) }
        NavCard(Icons.Filled.Inventory2, "Stall Stock", "View books and quantities") { onGo(LiveTab.Stock) }
        NavCard(Icons.Filled.BarChart, "Performance", "Sales, incentives & reports") { onGoReports(ReportsSection.Performance) }

        OrnamentTitle("My account")
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.5.dp, GoldSoft)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(SaffronSoft), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Person, contentDescription = null, tint = SaffronDeep)
                }
                Column(Modifier.weight(1f)) {
                    Text(session.displayName.ifBlank { session.username }, style = MaterialTheme.typography.titleMedium, color = Navy)
                    Muted(
                        listOf(roleLabel(session.role), session.employeeCode.takeIf { it.isNotBlank() }?.let { "Code $it" })
                            .filterNotNull().joinToString(" • ")
                    )
                }
                OutlinedButton(enabled = !session.busy, onClick = onLogout, border = BorderStroke(1.dp, Danger.copy(alpha = 0.6f))) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = Danger, modifier = Modifier.size(18.dp))
                    Text(" Logout", color = Danger, fontWeight = FontWeight.Medium)
                }
            }
        }
        Muted("Incentive is an estimate until the shift is closed and approved.")
        Spacer(Modifier.height(8.dp))
    }
}

/** White card: stall name, shift/business date and a green "Shift Active" pill (or the reason selling is blocked). */
@Composable
private fun StallCard(session: LiveSession) {
    val reason = session.shiftUnavailableReason
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(0.8.dp, Gold.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(Brush.linearGradient(listOf(GoldSoft, Gold))), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Person, contentDescription = null, tint = Navy)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (session.stallId.isEmpty()) "Choose your stall" else session.locationName(session.stallId),
                    style = MaterialTheme.typography.titleMedium, color = Navy, fontWeight = FontWeight.Bold
                )
                Muted(
                    when {
                        session.stallId.isEmpty() -> "Tap your stall below"
                        reason == null -> "Shift • ${session.openShift?.optString("business_date").orEmpty().take(10)}"
                        else -> reason
                    }
                )
            }
            if (session.stallId.isNotEmpty()) {
                val ok = reason == null
                Surface(color = if (ok) Success else Danger.copy(alpha = 0.12f), shape = RoundedCornerShape(50)) {
                    Text(
                        if (ok) "● Shift Active" else "Not selling",
                        color = if (ok) Color.White else Danger,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

fun roleLabel(role: String): String = when (role) {
    "seller" -> "Seller"
    "stall_manager" -> "Stall manager"
    "godown_manager" -> "Godown keeper"
    "super_admin" -> "Admin"
    "auditor" -> "Auditor"
    else -> role
}

private fun dashLong(dash: JSONObject?, vararg keys: String): Long {
    if (dash == null) return 0L
    for (k in keys) if (dash.has(k) && dash.optLong(k) != 0L) return dash.optLong(k)
    return 0L
}

private fun dashInt(dash: JSONObject?, vararg keys: String): Int {
    if (dash == null) return 0
    for (k in keys) if (dash.has(k)) return dash.optInt(k)
    return 0
}
