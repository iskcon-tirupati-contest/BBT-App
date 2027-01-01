package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.AssignmentReturn
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCodeScanner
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyMid
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.SaffronSoft
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONObject

/** My page: my shift, today at the stall, my money, and everything about me. */
@Composable
fun MyPageTab(session: LiveSession, onSelectStall: (String) -> Unit, onGo: (LiveTab) -> Unit, onGoReports: (ReportsSection) -> Unit, onLogout: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            salutation(session.displayName.ifBlank { session.username }) + " 🙏",
            style = MaterialTheme.typography.titleMedium, color = Navy, fontWeight = FontWeight.Bold
        )
        if (session.canSellRole) ShiftAttendanceBanner(session)
        StallPicker(session, onSelectStall)
        WalletCard(session, session.dashboard, session.incentiveEstimate, Modifier)
        session.payrollMe?.let { p -> MonthPayCard(p, Modifier) { onGoReports(ReportsSection.Incentives) } }
        val packs = incomingChallans(session)
        Card(
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.5.dp, GoldSoft)
        ) {
            PageRow("My performance", "Sales tables, attendance, incentive") { onGoReports(ReportsSection.Performance) }
            PageRow("My earnings", "Salary and incentive of this month") { onGoReports(ReportsSection.Incentives) }
            PageRow("Books to check", if (packs > 0) "$packs ${if (packs == 1) "pack is" else "packs are"} waiting for you" else "Packs sent to your stall", packs) { onGo(LiveTab.Stock) }
            PageRow("Notifications", if (session.unread > 0) "${session.unread} new" else "Messages from the office", session.unread) { session.message = ""; session.showNotifications = true }
        }
        AccountCard(session, onLogout)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun PageRow(title: String, sub: String, badge: Int = 0, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().bouncyClick(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Navy, fontWeight = FontWeight.Bold)
            Muted(sub)
        }
        if (badge > 0) Box(Modifier.padding(end = 8.dp).size(24.dp).clip(CircleShape).background(SaffronDeep), contentAlignment = Alignment.Center) { Text("$badge", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Navy)
    }
}

/** Saffron gradient card (like a wallet balance card): stall, live shift pill, big count-up total, three mini figures. */
@Composable
private fun WalletCard(session: LiveSession, dash: JSONObject?, estimate: JSONObject?, modifier: Modifier) {
    val reason = session.shiftUnavailableReason
    val ok = session.stallId.isNotEmpty() && reason == null
    Box(
        modifier.fillMaxWidth()
            .shadow(14.dp, RoundedCornerShape(26.dp), ambientColor = SaffronDeep, spotColor = SaffronDeep)
            .clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(Color(0xFFF7A443), Saffron, SaffronDeep, Color(0xFFC2471A))))
            .shine(periodMs = 4600, alpha = 0.16f)
    ) {
        RotatingMandala(Modifier.size(220.dp).align(Alignment.TopEnd).offset(x = 70.dp, y = (-70).dp), color = Color.White, alpha = 0.14f)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (session.stallId.isEmpty()) "Choose your stall" else session.locationName(session.stallId),
                        color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1
                    )
                    Text(
                        when {
                            session.stallId.isEmpty() -> "Tap your stall below"
                            reason == null -> "Shift • " + prettyDate(asBusinessDay(session.openShift?.optString("business_date")))
                            else -> reason
                        },
                        color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, maxLines = 2
                    )
                }
                if (session.stallId.isNotEmpty()) {
                    Surface(color = Color.White.copy(alpha = if (ok) 0.95f else 0.22f), shape = RoundedCornerShape(50)) {
                        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (ok) PulseDot(Success, 8.dp) else Spacer(Modifier.width(8.dp))
                            Text(
                                if (ok) "Shift Active" else "Not selling",
                                color = if (ok) Success else Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Today at this stall", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
            AnimatedRupees(
                dashLong(dash, "todayStallSalesPaise"),
                style = MaterialTheme.typography.displaySmall.copy(fontFamily = FontFamily.Serif, fontSize = 40.sp),
                color = Color.White, fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(12.dp))
            Surface(color = Color.White.copy(alpha = 0.16f), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    MiniFigure("Books", Modifier.weight(1f)) {
                        AnimatedCount(dashInt(dash, "todayBooksDistributed").toLong(), MaterialTheme.typography.titleLarge, Color.White)
                    }
                    Box(Modifier.width(1.dp).height(30.dp).background(Color.White.copy(alpha = 0.35f)))
                    MiniFigure("My sales", Modifier.weight(1f)) {
                        AnimatedRupees(dashLong(dash, "personalSalesTodayPaise"), MaterialTheme.typography.titleLarge, Color.White)
                    }
                    Box(Modifier.width(1.dp).height(30.dp).background(Color.White.copy(alpha = 0.35f)))
                    MiniFigure("My credit", Modifier.weight(1f)) {
                        AnimatedRupees(
                            dashLong(estimate, "allocatedSalesCreditPaise").takeIf { it > 0 }
                                ?: dashLong(dash, "allocatedSalesCreditPaise"),
                            MaterialTheme.typography.titleLarge, GoldSoft
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniFigure(label: String, modifier: Modifier, value: @Composable () -> Unit) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        value()
        Text(label, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun AccountCard(session: LiveSession, onLogout: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.5.dp, GoldSoft)
    ) {
        Row(
            Modifier.fillMaxWidth().bouncyClick { session.message = ""; session.showMyProfile = true }.padding(start = 14.dp, end = 14.dp, top = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Person, contentDescription = null, tint = Navy, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("My profile", color = Navy, fontWeight = FontWeight.Bold)
                Muted("Your details and documents")
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Navy)
        }
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(Brush.linearGradient(listOf(GoldSoft, Gold))),
                contentAlignment = Alignment.Center
            ) {
                val initial = session.displayName.ifBlank { session.username }.trim().firstOrNull()?.uppercaseChar()
                if (initial != null) Text("$initial", color = Navy, fontWeight = FontWeight.Bold, fontSize = 20.sp, fontFamily = FontFamily.Serif)
                else Icon(Icons.Filled.Person, contentDescription = null, tint = Navy)
            }
            Column(Modifier.weight(1f)) {
                Text(session.displayName.ifBlank { session.username }, style = MaterialTheme.typography.titleMedium, color = Navy)
                Muted(
                    listOf(roleLabel(session.role))
                        .filterNotNull().joinToString(" • ")
                )
            }
            OutlinedButton(enabled = !session.busy, onClick = onLogout, border = BorderStroke(1.dp, Danger.copy(alpha = 0.6f))) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = Danger, modifier = Modifier.size(18.dp))
                Text(" Logout", color = Danger, fontWeight = FontWeight.Medium)
            }
        }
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
