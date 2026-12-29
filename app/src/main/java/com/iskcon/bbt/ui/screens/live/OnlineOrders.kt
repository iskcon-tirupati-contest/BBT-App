package com.iskcon.bbt.ui.screens.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// Online store orders (brihatmridangavidyalaya.com), Phase 26: same API as the website's /admin "Online orders".
// Pack → ship (courier + tracking) → delivered; admin can cancel (books go back), retry a review order, mark refunds.

private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
private val orderFilters = listOf("open" to "To do", "paid" to "To pack", "packed" to "To ship", "shipped" to "Shipped", "needs_review" to "Review", "refund_due" to "Refund due", "delivered" to "Delivered", "all" to "All")
private fun statusLabel(s: String) = s.replace('_', ' ').replaceFirstChar { it.uppercase() }
private fun statusColor(s: String) = when (s) {
    "paid" -> Saffron
    "packed", "shipped" -> Navy
    "delivered" -> Success
    "needs_review", "cancelled" -> Danger
    else -> Muted2
}

@Composable
fun AdminOnlineOrdersTab(session: LiveSession, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject) {
    var filter by remember { mutableStateOf("open") }
    var summary by remember { mutableStateOf<JSONObject?>(null) }
    var rows by remember { mutableStateOf<List<JSONObject>?>(null) }
    var error by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var openId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(filter, reload) {
        error = ""
        runCatching {
            summary = JSONObject(request("/shop/admin/summary", session.token))
            rows = JSONArray(request(queryPath("/shop/admin/orders", mapOf("status" to filter)), session.token)).objs()
        }.onFailure { error = it.message ?: "Could not load online orders" }
    }
    val id = openId
    if (id != null) {
        BackHandler { openId = null }
        OrderDetail(session, id, run, submit, onClose = { openId = null; reload++ })
        return
    }
    Column(Modifier.fillMaxSize().background(Ivory).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val s = summary
        Box(Modifier.fillMaxWidth().staggerIn(0).clip(RoundedCornerShape(22.dp)).background(RoyalNavy)) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ONLINE STORE", color = GoldSoft, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = { reload++ }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = GoldSoft) }
                }
                Text(formatRupees(s?.optLong("today_paise") ?: 0), color = Color.White, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif), fontWeight = FontWeight.Bold)
                Text("today · ${s?.optInt("today_orders") ?: 0} orders · month ${formatRupees(s?.optLong("month_paise") ?: 0)}", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                Row {
                    listOf("To pack" to "to_pack", "To ship" to "to_ship", "In transit" to "in_transit", "Review" to "needs_review").forEach { (label, key) ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${s?.optInt(key) ?: 0}", color = if (key == "needs_review" && (s?.optInt(key) ?: 0) > 0) Color(0xFFFFB4A8) else Color(0xFFFFE08A), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(label, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            orderFilters.forEach { (k, label) -> AdminChip(label, filter == k) { rows = null; filter = k } }
        }
        if (error.isNotEmpty()) Text(error, color = Danger)
        val list = rows
        if (list == null && error.isEmpty()) repeat(3) { Box(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(16.dp)).shimmer()) }
        if (list != null && list.isEmpty()) Text("No orders here.", color = Muted2, modifier = Modifier.padding(20.dp))
        list?.forEachIndexed { i, o ->
            Surface(
                color = Color.White, shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().staggerIn(i + 1).border(1.dp, GoldSoft.copy(alpha = 0.6f), RoundedCornerShape(16.dp)).bouncyClick { openId = o.optString("id") }
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(o.optString("order_no"), color = NavyDeep, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("${o.optString("customer_name")} · ${o.optString("city")}", color = Muted2, style = MaterialTheme.typography.bodySmall)
                        Text("${o.optInt("items")} books · ${o.optString("created_at").take(10)}", color = Muted2, style = MaterialTheme.typography.labelSmall)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(formatRupees(o.optLong("total_paise")), color = NavyDeep, fontWeight = FontWeight.Bold)
                        Text(statusLabel(o.optString("status")) + if (o.optBoolean("refund_due")) " · refund" else "", color = statusColor(o.optString("status")), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun OrderDetail(session: LiveSession, id: String, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, onClose: () -> Unit) {
    var o by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var courier by remember { mutableStateOf("India Post") }
    var tracking by remember { mutableStateOf("") }
    var confirmCancel by remember { mutableStateOf(false) }
    LaunchedEffect(reload) {
        runCatching { JSONObject(request("/shop/admin/orders/$id", session.token)) }.onSuccess { o = it; if (it.optString("courier").isNotEmpty()) courier = it.optString("courier") }.onFailure { error = it.message ?: "Could not load order" }
    }
    fun act(action: String, extra: JSONObject.() -> Unit = {}) = run {
        val r = submit("/shop/admin/orders/action", JSONObject().put("requestId", UUID.randomUUID().toString()).put("orderId", id).put("action", action).apply(extra))
        session.message = "${r.optString("order_no")}: ${statusLabel(r.optString("status"))}"
        reload++
    }
    val isAdmin = session.role == "super_admin"
    Column(Modifier.fillMaxSize().background(Ivory).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("‹ Orders", color = Navy) }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { reload++ }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = Navy) }
        }
        if (error.isNotEmpty()) Text(error, color = Danger)
        val d = o ?: return@Column
        val status = d.optString("status")
        Text("Order ${d.optString("order_no")}", style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif), color = NavyDeep, fontWeight = FontWeight.Bold)
        Text(statusLabel(status) + if (d.optBoolean("refund_due")) " · refund due" else "", color = statusColor(status), fontWeight = FontWeight.Bold)
        if (d.optString("review_reason").isNotEmpty() && !d.isNull("review_reason")) Text(d.optString("review_reason"), color = Danger, style = MaterialTheme.typography.bodySmall)
        PayPanel("Deliver to", icon = Icons.Filled.LocalShipping) {
            listOf(d.optString("customer_name"), d.optString("address_line1"), d.optString("address_line2").takeIf { !d.isNull("address_line2") },
                "${d.optString("city")}, ${d.optString("state")} ${d.optString("pincode")}", "📞 ${d.optString("phone")}", d.optString("email").takeIf { !d.isNull("email") })
                .filterNot { it.isNullOrBlank() }.forEach { Text(it!!, color = NavyDeep) }
            if (!d.isNull("customer_note")) Text("Note: ${d.optString("customer_note")}", color = Muted2, style = MaterialTheme.typography.bodySmall)
        }
        PayPanel("Books · ${formatRupees(d.optLong("total_paise"))}") {
            d.optJSONArray("lines").objs().forEach { l ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text("${l.optInt("quantity")} × ${l.optString("title")} (${l.optString("language")})", color = NavyDeep, modifier = Modifier.weight(1f))
                    Text(formatRupees(l.optLong("price_paise") * l.optInt("quantity")), color = NavyDeep)
                }
            }
            Text("Delivery ${formatRupees(d.optLong("shipping_paise"))} · ships from ${d.optString("location_name")}", color = Muted2, style = MaterialTheme.typography.bodySmall)
            Text(if (d.isNull("paid_at")) "Not paid" else "Paid ${formatRupees(d.optLong("paid_amount_paise"))} · ${d.optString("razorpay_payment_id")}", color = if (d.isNull("paid_at")) Danger else Success, style = MaterialTheme.typography.bodySmall)
        }
        val busy = session.busy || session.pending.isNotEmpty()
        if (status == "paid") GoldPill("Mark packed", Icons.Filled.CheckCircle, Modifier.fillMaxWidth(), enabled = !busy) { act("pack") }
        if (status == "paid" || status == "packed") PayPanel("Ship", icon = Icons.Filled.LocalShipping) {
            OutlinedTextField(courier, { courier = it }, label = { Text("Courier") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(tracking, { tracking = it }, label = { Text("Tracking number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            GoldPill("Mark shipped", Icons.Filled.LocalShipping, Modifier.fillMaxWidth(), enabled = !busy && courier.isNotBlank() && tracking.isNotBlank()) {
                act("ship") { put("courier", courier.trim()); put("trackingNo", tracking.trim()) }
            }
        }
        if (status == "shipped") {
            Text("${d.optString("courier")} · ${d.optString("tracking_no")}", color = NavyDeep)
            GoldPill("Mark delivered", Icons.Filled.CheckCircle, Modifier.fillMaxWidth(), enabled = !busy) { act("deliver") }
        }
        if (isAdmin) {
            if (status == "needs_review") GoldPill("Retry: take stock now", Icons.Filled.Refresh, Modifier.fillMaxWidth(), enabled = !busy) { act("retry") }
            if (d.optBoolean("refund_due")) TextButton(onClick = { act("refunded") }, enabled = !busy) { Text("Refund done in Razorpay", color = Navy) }
            if (status in setOf("pending_payment", "paid", "packed", "needs_review", "expired")) {
                if (!confirmCancel) TextButton(onClick = { confirmCancel = true }, enabled = !busy) { Text("Cancel order", color = Danger) }
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Cancel? Books go back to stock.", color = Danger, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { confirmCancel = false; act("cancel") }) { Text("Yes, cancel", color = Danger, fontWeight = FontWeight.Bold) }
                    TextButton(onClick = { confirmCancel = false }) { Text("No", color = Navy) }
                }
            }
        }
        Spacer(Modifier.width(1.dp).height(30.dp).background(Gold.copy(alpha = 0f)))
    }
}
