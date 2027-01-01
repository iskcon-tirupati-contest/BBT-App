package com.iskcon.bbt.ui.screens.live

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.iskcon.bbt.Push
import com.iskcon.bbt.ui.theme.BbtAdminTheme
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Bell with the number of unread messages, on every role's first screen. */
@Composable
internal fun NotificationBell(session: LiveSession) {
    IconButton(onClick = { session.message = ""; session.showNotifications = true }, modifier = Modifier.size(42.dp)) {
        Box {
            Icon(Icons.Filled.Notifications, contentDescription = if (session.unread > 0) "Notifications, ${session.unread} new" else "Notifications", tint = GoldSoft)
            if (session.unread > 0) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 7.dp, y = (-6).dp).size(17.dp).clip(CircleShape).background(Danger), contentAlignment = Alignment.Center
            ) { Text(if (session.unread > 9) "9+" else "${session.unread}", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
        }
    }
}

/**
 * Registers this phone after login, asks once for the Android permission, keeps the bell's number fresh and
 * opens the right screen when a notification is tapped.
 */
@Composable
internal fun NotificationsHost(session: LiveSession, ready: Boolean, run: (suspend () -> Unit) -> Unit, refreshAll: suspend () -> Unit) {
    val context = LocalContext.current
    val loggedIn = ready && session.token.isNotEmpty()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(session.token, ready) {
        if (!ready) return@LaunchedEffect
        if (session.token.isEmpty()) return@LaunchedEffect // alerts go on when only the login ran out; logging out ends them
        if (Build.VERSION.SDK_INT >= 33 && !Push.allowed(context) && !Push.prefs(context).getBoolean("asked", false)) {
            Push.prefs(context).edit().putBoolean("asked", true).apply()
            ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        while (true) {
            val done = runCatching { Push.register(context, session.token) }.getOrDefault(false) // does nothing when nothing changed
            kotlinx.coroutines.delay(if (done) 10 * 60_000L else 30_000L)
        }
    }
    LaunchedEffect(session.token, ready, Push.arrived) {
        while (loggedIn) {
            runCatching { session.unread = JSONObject(request("/me/notifications", session.token)).optInt("unread") }
            kotlinx.coroutines.delay(60_000)
        }
    }
    val opened = Push.opened
    LaunchedEffect(opened, loggedIn) {
        if (opened == null || !loggedIn) return@LaunchedEffect
        Push.opened = null
        // Never away from a payment or from the shift photo.
        if (LiveSellBridge.paying || session.attendanceAction != null) return@LaunchedEffect
        openTarget(session, opened.first)
        run {
            if (opened.second > 0) runCatching {
                request("/me/notifications/read", session.token, JSONObject().put("opened", opened.second))
                Push.arrived++
            }
            refreshAll()
        }
    }
}

/** The screen a message is about, for the role that is logged in. */
private fun openTarget(session: LiveSession, target: String) {
    session.showNotifications = false
    val sells = !session.isSuperAdmin && !session.isGodownKeeper && !session.isBbtAdmin && !session.isAllocator // their profile is a page of the menu
    session.showMyProfile = target == "profile" && !sells
    if (session.showMyProfile) return
    when {
        session.isSuperAdmin -> session.adminTab = when (target) {
            "approvals" -> { session.showApprovals = true; AdminTab.Staff }
            "restock" -> { session.showRestock = true; AdminTab.Shifts }
            "shifts" -> AdminTab.Shifts
            "reports" -> AdminTab.Reports
            "purchases" -> AdminTab.Purchases
            "orders" -> AdminTab.Orders
            "challans", "stock" -> { session.inventorySection = InventorySection.Challans; AdminTab.Stock }
            "pay" -> AdminTab.Payroll
            else -> AdminTab.Home
        }
        session.isGodownKeeper -> if (target == "challans") session.inventorySection = InventorySection.Challans
        session.isBbtAdmin -> Unit // one screen: purchases
        target == "stock" -> session.selectedTab = LiveTab.Stock
        else -> { ProfileTabs.page = if (target == "profile") ProfileTabs.DETAILS else ProfileTabs.PERFORMANCE; session.selectedTab = LiveTab.Me }
    }
}

private fun clockIst(iso: String): String = runCatching {
    java.time.OffsetDateTime.parse(iso).atZoneSameInstant(java.time.ZoneId.of("Asia/Kolkata")).format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH))
}.getOrDefault("")

private fun look(kind: String): Pair<ImageVector, Color> = when (kind) {
    "shift", "reminder" -> Icons.Filled.Schedule to Navy
    "late", "ticket" -> Icons.Filled.ReportProblem to Danger
    "registration" -> Icons.Filled.HowToReg to Success
    "sale" -> Icons.Filled.CurrencyRupee to Success
    "stall", "extension" -> Icons.Filled.Schedule to SaffronDeep
    "restock", "pack" -> Icons.Filled.Inventory2 to SaffronDeep
    "incoming", "delivered", "purchase" -> Icons.Filled.LocalShipping to Success
    "online" -> Icons.Filled.ShoppingCart to SaffronDeep
    "pay" -> Icons.Filled.CurrencyRupee to Success
    "profile" -> Icons.Filled.Person to Navy
    else -> Icons.Filled.Notifications to Navy
}

/** Everything that was sent in the last 60 days, newest first. Opening the list marks it as read. */
@Composable
internal fun NotificationsScreen(session: LiveSession, onClose: () -> Unit) = BbtAdminTheme {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<JSONObject>?>(null) }
    var error by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var allowed by remember { mutableStateOf(Push.allowed(context)) }
    LifecycleResumeEffect(Unit) { allowed = Push.allowed(context); onPauseOrDispose { } }
    BackHandler { onClose() }
    LaunchedEffect(attempt, Push.arrived) {
        error = ""
        try {
            val r = JSONObject(request("/me/notifications", session.token))
            val list = r.optJSONArray("items").toObjectList()
            items = list
            if (r.optInt("unread") > 0) runCatching { request("/me/notifications/read", session.token, JSONObject().put("upTo", list.first().optInt("id"))) }
            session.unread = 0
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { if (items == null) error = e.message ?: "Connection failed" }
    }
    Column(Modifier.fillMaxSize().background(Ivory).statusBarsPadding().navigationBarsPadding()) {
        MoreBackRow("Notifications", onClose, Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
        if (!allowed) RoyalCard(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.NotificationsOff, contentDescription = null, tint = Danger)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Notifications are off on this phone", color = Navy, fontWeight = FontWeight.Bold)
                    Text("You see messages only here, not when the app is closed.", color = Muted2, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                        .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))) } }
                }) { Text("Turn on") }
            }
        }
        val list = items
        when {
            error.isNotEmpty() -> Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(error, color = Danger)
                TextButton(onClick = { attempt++ }) { Text("Try again") }
            }
            list == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Navy) }
            list.isEmpty() -> RoyalEmpty(Icons.Filled.Notifications, "No messages yet.\nNews about your work appears here.", Modifier.padding(top = 60.dp))
            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                list.groupBy { istDate(it.optString("createdAt")) }.forEach { (day, ofDay) ->
                    item(key = "day$day") {
                        val today = todayIst()
                        Text(
                            when (day) { today -> "Today"; today.minusDays(1) -> "Yesterday"; else -> prettyDate(day.toString()) },
                            color = Muted2, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 4.dp, top = 8.dp)
                        )
                    }
                    items(ofDay, key = { it.optInt("id") }) { n -> NotificationRow(n) { Push.opened = n.optString("target") to 0 } }
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(n: JSONObject, onOpen: () -> Unit) {
    val (icon, color) = look(n.optString("kind"))
    val fresh = !n.optBoolean("read")
    RoyalCard(onClick = onOpen) {
        Row {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(n.optString("title"), color = Navy, fontWeight = if (fresh) FontWeight.Bold else FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (fresh) Box(Modifier.padding(start = 8.dp).size(9.dp).clip(CircleShape).background(SaffronDeep))
                }
                Text(n.optString("body"), color = Muted2, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(2.dp))
                Text(clockIst(n.optString("createdAt")), color = Muted2.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
