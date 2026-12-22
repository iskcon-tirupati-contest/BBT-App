package com.iskcon.bbt.ui.screens.live

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

/*
 * Buying books (BBT admin; the super admin approves). Plain words everywhere:
 *   Order  →  Approve  →  Send  →  Receive  →  Pay
 * Sections: Overview (what needs doing), Orders, Suppliers, Payments. Inner pages slide in from the right
 * and Back always returns one step.
 */

private enum class BuySection(val label: String) { Home("Overview"), Orders("Orders"), Suppliers("Suppliers"), Money("Payments") }

private sealed class BuyPage {
    data class Order(val id: String) : BuyPage()
    data class EditOrder(val detail: JSONObject?, val supplierId: String?) : BuyPage()
    data class Receive(val detail: JSONObject) : BuyPage()
    data class Supplier(val id: String) : BuyPage()
}

private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
private fun JSONObject.txt(k: String): String = optString(k).takeIf { it.isNotBlank() && it != "null" }.orEmpty()

private data class StatusLook(val label: String, val color: Color, val hint: String)

private fun statusLook(s: String): StatusLook = when (s) {
    "draft" -> StatusLook("Draft", Muted2, "Not sent yet. Edit it, then send for approval.")
    "pending" -> StatusLook("Waiting for approval", Saffron, "The super admin must approve it before it can be sent.")
    "approved" -> StatusLook("Approved", Success, "Download it and send it to the supplier. Receive the books when they arrive.")
    "rejected" -> StatusLook("Rejected", Danger, "Fix what the super admin asked and send it again.")
    "receiving" -> StatusLook("Partly received", Navy, "Some books have arrived. Receive the rest, or close the order.")
    "received" -> StatusLook("All received", Success, "Every book has arrived. Pay the bills.")
    "closed" -> StatusLook("Closed", Muted2, "Finished without the remaining books.")
    "cancelled" -> StatusLook("Cancelled", Muted2, "This order will not be used.")
    else -> StatusLook(s, Muted2, "")
}

private val METHODS = listOf("bank_transfer" to "Bank transfer", "upi" to "UPI", "cheque" to "Cheque", "cash" to "Cash")
private fun methodLabel(m: String) = METHODS.firstOrNull { it.first == m }?.second ?: if (m == "razorpayx") "RazorpayX" else m

/** Purchasing for the BBT admin (own app home) and the super admin (More → Purchases). */
@Composable
fun PurchasingWorkspace(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject
) {
    val approver = session.isSuperAdmin
    val buyer = session.isSuperAdmin || session.isBbtAdmin
    var section by rememberSaveable { mutableStateOf(BuySection.Home) }
    val stack = remember { mutableStateListOf<BuyPage>() }
    var suppliers by remember { mutableStateOf(emptyList<JSONObject>()) }
    var orders by remember { mutableStateOf(emptyList<JSONObject>()) }
    var payments by remember { mutableStateOf(emptyList<JSONObject>()) }
    var payouts by remember { mutableStateOf(emptyList<JSONObject>()) }
    var editSupplier by remember { mutableStateOf<JSONObject?>(null) }
    var payFor by remember { mutableStateOf<Pair<JSONObject, String?>?>(null) } // supplier detail, bill id
    var reloadKey by remember { mutableIntStateOf(0) }

    suspend fun loadLists() = coroutineScope {
        val t = session.token
        val s = async { rows(request("/suppliers", t)) }
        val o = async { rows(request("/purchase-orders", t)) }
        val p = async { rows(request("/supplier-payments", t)) }
        val b = async { rows(request("/bank-payouts", t)) }
        val sum = async { JSONObject(request("/purchasing/summary", t)) }
        suppliers = s.await(); orders = o.await(); payments = p.await(); payouts = b.await()
        session.purchasing = sum.await()
    }
    LaunchedEffect(reloadKey) { run { loadLists() } }
    fun changed() { reloadKey++ }
    fun push(p: BuyPage) { stack.add(p) }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = stack.isNotEmpty()) { pop() }
    BackHandler(enabled = stack.isEmpty() && section != BuySection.Home) { section = BuySection.Home }

    suspend fun openPay(supplierId: String, billId: String?) {
        payFor = JSONObject(request("/suppliers/$supplierId", session.token)) to billId
    }

    AnimatedContent(
        targetState = stack.lastOrNull(),
        transitionSpec = {
            val forward = targetState != null && (initialState == null || stack.size > 1)
            (slideInHorizontally(tween(380, easing = FastOutSlowInEasing)) { w -> if (forward) w / 3 else -w / 3 } + fadeIn(tween(300))) togetherWith
                (slideOutHorizontally(tween(320)) { w -> if (forward) -w / 5 else w / 5 } + fadeOut(tween(200)))
        },
        label = "buyPage",
        modifier = Modifier.fillMaxSize().background(Ivory)
    ) { page ->
        when (page) {
            null -> Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().background(Color.White).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BuySection.values().forEach { s ->
                        val badge = when (s) {
                            BuySection.Orders -> session.purchasing?.optInt(if (approver) "pending_approval" else "to_receive") ?: 0
                            BuySection.Money -> session.purchasing?.optInt("payouts_to_match") ?: 0
                            else -> 0
                        }
                        AdminChip(s.label + if (badge > 0) " • $badge" else "", section == s) { section = s }
                    }
                }
                when (section) {
                    BuySection.Home -> BuyOverview(session, orders, approver, buyer,
                        onSection = { section = it },
                        onNewOrder = { push(BuyPage.EditOrder(null, null)) },
                        onOrder = { push(BuyPage.Order(it)) },
                        onAddSupplier = { editSupplier = JSONObject() })
                    BuySection.Orders -> OrdersList(orders, buyer, onOrder = { push(BuyPage.Order(it)) }, onNew = { push(BuyPage.EditOrder(null, null)) })
                    BuySection.Suppliers -> SuppliersList(suppliers, buyer, onOpen = { push(BuyPage.Supplier(it)) }, onAdd = { editSupplier = JSONObject() })
                    BuySection.Money -> MoneyList(session, suppliers, payments, payouts, buyer, run, submit,
                        onPay = { id -> run { openPay(id, null) } }, onChanged = { changed() })
                }
            }
            is BuyPage.Order -> OrderPage(session, page.id, approver, buyer, run, submit,
                onBack = { pop() },
                onEdit = { d -> push(BuyPage.EditOrder(d, null)) },
                onReceive = { d -> push(BuyPage.Receive(d)) },
                onPay = { sid, bid -> run { openPay(sid, bid) } },
                onChanged = { changed() }, reloadKey = reloadKey)
            is BuyPage.EditOrder -> OrderEditor(session, page.detail, page.supplierId, suppliers, run, submit,
                onBack = { pop() },
                onSaved = { poId -> pop(); if (stack.lastOrNull() !is BuyPage.Order) push(BuyPage.Order(poId)); changed() })
            is BuyPage.Receive -> ReceivePage(session, page.detail, run, submit,
                onBack = { pop() }, onDone = { pop(); changed() })
            is BuyPage.Supplier -> SupplierPage(session, page.id, buyer, run, submit, reloadKey,
                onBack = { pop() },
                onEdit = { editSupplier = it },
                onOrder = { push(BuyPage.Order(it)) },
                onNewOrder = { push(BuyPage.EditOrder(null, page.id)) },
                onPay = { bid -> run { openPay(page.id, bid) } },
                onChanged = { changed() })
        }
    }

    editSupplier?.let { s ->
        SupplierDialog(s, onDismiss = { editSupplier = null }) { body ->
            run {
                val r = submit("/suppliers/save", body.put("requestId", newRequestId()))
                session.message = if (s.has("id")) "Supplier saved" else "Supplier added"
                editSupplier = null
                changed()
                if (!s.has("id")) push(BuyPage.Supplier(r.optString("supplierId")))
            }
        }
    }
    payFor?.let { (detail, billId) ->
        PayDialog(detail, billId, onDismiss = { payFor = null }) { body ->
            run {
                submit("/supplier-payments", body.put("requestId", newRequestId()))
                session.message = "Payment of ${formatRupees(body.optLong("amountPaise"))} recorded"
                payFor = null
                changed()
            }
        }
    }
}

// ---------------------------------------------------------------- Overview

@Composable
private fun BuyOverview(
    session: LiveSession, orders: List<JSONObject>, approver: Boolean, buyer: Boolean,
    onSection: (BuySection) -> Unit, onNewOrder: () -> Unit, onOrder: (String) -> Unit, onAddSupplier: () -> Unit
) {
    val s = session.purchasing
    val due = s?.optLong("due_paise") ?: 0L
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            RoyalHero(
                "Money owed to suppliers", formatRupees(due), Modifier.staggerIn(0),
                sub = "Bills ${formatRupees(s?.optLong("billed_paise") ?: 0)} • paid ${formatRupees(s?.optLong("paid_paise") ?: 0)}",
                figures = listOf(
                    "Waiting approval" to "${s?.optInt("pending_approval") ?: 0}",
                    "To receive" to "${s?.optInt("to_receive") ?: 0}",
                    "Unpaid bills" to "${s?.optInt("unpaid_bills") ?: 0}"
                )
            )
        }
        item { Column(Modifier.staggerIn(1)) { StepStrip(s) } }
        if (buyer) item {
            Column(Modifier.staggerIn(2)) {
                QuickActionGrid(4, listOf<@Composable (Modifier) -> Unit>(
                    { m -> QuickAction(Icons.Filled.Add, "New order", listOf(Saffron, Color(0xFFE0661A)), m, onClick = onNewOrder) },
                    { m -> QuickAction(Icons.Filled.LocalShipping, "Receive", listOf(Navy, NavyDeep), m, badge = (s?.optInt("to_receive") ?: 0).takeIf { it > 0 }?.toString()) { onSection(BuySection.Orders) } },
                    { m -> QuickAction(Icons.Filled.Payments, "Pay", listOf(Success, Color(0xFF136B3A)), m, badge = (s?.optInt("unpaid_bills") ?: 0).takeIf { it > 0 }?.toString()) { onSection(BuySection.Money) } },
                    { m -> QuickAction(Icons.Filled.Storefront, "Supplier", listOf(Gold, Color(0xFFB07B1E)), m, onClick = onAddSupplier) },
                ))
            }
        }
        val waiting = orders.filter { it.optString("status") == "pending" }
        if (waiting.isNotEmpty()) {
            item { SectionHeader(if (approver) "Waiting for your approval" else "Waiting for the super admin") }
            items(waiting, key = { "w" + it.optString("id") }) { o -> OrderCard(o) { onOrder(o.optString("id")) } }
        }
        val approved = orders.filter { it.optString("status") in setOf("approved", "receiving") }
        if (approved.isNotEmpty()) {
            item { SectionHeader("Books on the way") }
            items(approved.take(5), key = { "a" + it.optString("id") }) { o -> OrderCard(o) { onOrder(o.optString("id")) } }
        }
        val rejected = orders.filter { it.optString("status") == "rejected" }
        if (rejected.isNotEmpty() && buyer) {
            item { SectionHeader("Sent back to fix") }
            items(rejected, key = { "r" + it.optString("id") }) { o -> OrderCard(o) { onOrder(o.optString("id")) } }
        }
        if ((s?.optInt("payouts_to_match") ?: 0) > 0) item {
            RoyalCard(onClick = { onSection(BuySection.Money) }) {
                Text("${s!!.optInt("payouts_to_match")} bank payments need a supplier", color = Saffron, fontWeight = FontWeight.Bold)
                Text("RazorpayX reported money sent. Tap to say which supplier it was for.", color = Muted2, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (orders.isEmpty()) item { RoyalEmpty(Icons.Filled.Inventory2, "No orders yet. Add a supplier, then tap New order.") }
    }
}

/** Order → Approve → Send → Receive → Pay, each with how many are at that step. */
@Composable
private fun StepStrip(s: JSONObject?) {
    val steps = listOf(
        Triple("Order", Icons.Filled.Edit, s?.optInt("drafts") ?: 0),
        Triple("Approve", Icons.Filled.Verified, s?.optInt("pending_approval") ?: 0),
        Triple("Send", Icons.AutoMirrored.Filled.Send, 0),
        Triple("Receive", Icons.Filled.LocalShipping, s?.optInt("to_receive") ?: 0),
        Triple("Pay", Icons.Filled.Payments, s?.optInt("unpaid_bills") ?: 0),
    )
    RoyalCard(padding = 12) {
        Text("How buying works", color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            steps.forEachIndexed { i, (label, icon, n) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(if (n > 0) Brush.linearGradient(listOf(Saffron, Gold)) else Brush.linearGradient(listOf(Navy, NavyDeep))),
                            contentAlignment = Alignment.Center
                        ) { Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp)) }
                        if (n > 0) Surface(Modifier.align(Alignment.TopEnd), shape = CircleShape, color = Danger, border = BorderStroke(1.dp, Color.White)) {
                            Text("$n", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 5.dp))
                        }
                    }
                    Text("${i + 1}. $label", color = Navy, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Orders list

@Composable
private fun OrdersList(orders: List<JSONObject>, buyer: Boolean, onOrder: (String) -> Unit, onNew: () -> Unit) {
    val filters = listOf("All" to null, "Drafts" to setOf("draft"), "Waiting" to setOf("pending"), "Approved" to setOf("approved"),
        "Receiving" to setOf("receiving"), "Done" to setOf("received", "closed"), "Rejected" to setOf("rejected"), "Cancelled" to setOf("cancelled"))
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = orders.filter { o ->
        (filters[filter].second?.contains(o.optString("status")) ?: true) &&
            (query.isBlank() || listOf("po_label", "supplier_name", "location_name").any { o.txt(it).contains(query.trim(), ignoreCase = true) })
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { RoyalSearchPill(query, "Search order no. or supplier", { query = it }) }
                if (buyer) { Spacer(Modifier.width(8.dp)); GoldPill("New", Icons.Filled.Add, onClick = onNew) }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                filters.forEachIndexed { i, (label, set) ->
                    val n = if (set == null) orders.size else orders.count { it.optString("status") in set }
                    AdminChip("$label $n", filter == i) { filter = i }
                }
            }
        }
        if (shown.isEmpty()) item { RoyalEmpty(Icons.AutoMirrored.Filled.ReceiptLong, if (orders.isEmpty()) "No orders yet" else "No orders here") }
        items(shown, key = { it.optString("id") }) { o -> OrderCard(o) { onOrder(o.optString("id")) } }
    }
}

@Composable
private fun StatusPill(status: String) {
    val look = statusLook(status)
    Surface(shape = RoundedCornerShape(50), color = look.color.copy(alpha = 0.12f), border = BorderStroke(0.8.dp, look.color.copy(alpha = 0.5f))) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (status == "pending") PulseDot(Saffron, 8.dp) else Box(Modifier.size(8.dp).clip(CircleShape).background(look.color))
            Text(" " + look.label, color = look.color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun OrderCard(o: JSONObject, onClick: () -> Unit) {
    RoyalCard(onClick = onClick, padding = 12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(o.txt("po_label") + " • " + o.txt("supplier_name"), color = Navy, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${o.optInt("line_count")} titles • ${o.optInt("ordered_qty")} copies • to ${o.txt("location_name")}", color = Muted2, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            Text(formatRupees(o.optLong("total_paise")), color = Navy, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill(o.optString("status"))
            Spacer(Modifier.weight(1f))
            val ordered = o.optInt("ordered_qty")
            if (ordered > 0 && o.optString("status") in setOf("receiving", "received", "closed")) {
                Text("${o.optInt("received_qty")}/$ordered arrived", color = Muted2, style = MaterialTheme.typography.labelSmall)
            } else Text(prettyDate(o.txt("created_at")), color = Muted2, style = MaterialTheme.typography.labelSmall)
        }
    }
}

// ---------------------------------------------------------------- One order

@Composable
private fun OrderPage(
    session: LiveSession, id: String, approver: Boolean, buyer: Boolean,
    run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject,
    onBack: () -> Unit, onEdit: (JSONObject) -> Unit, onReceive: (JSONObject) -> Unit, onPay: (String, String) -> Unit,
    onChanged: () -> Unit, reloadKey: Int
) {
    val context = LocalContext.current
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var ask by remember { mutableStateOf<String?>(null) } // reject / cancel / close
    var local by remember { mutableIntStateOf(0) }
    LaunchedEffect(id, reloadKey, local) { run { detail = JSONObject(request("/purchase-orders/$id", session.token)) } }
    fun act(path: String, body: JSONObject, msg: String) = run {
        submit(path, body.put("requestId", newRequestId()).put("poId", id))
        session.message = msg
        local++; onChanged()
    }
    val d = detail
    Column(Modifier.fillMaxSize()) {
        MoreBackRow(d?.optJSONObject("order")?.txt("po_label") ?: "Order", onBack, Modifier.background(Color.White).padding(horizontal = 12.dp, vertical = 8.dp))
        if (d == null) { Box(Modifier.fillMaxWidth().padding(24.dp)) { Text("Loading…", color = Muted2) }; return@Column }
        val o = d.getJSONObject("order")
        val status = o.optString("status")
        val look = statusLook(status)
        val lines = d.optJSONArray("lines").objs()
        val bills = d.optJSONArray("bills").objs()
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                RoyalCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(o.txt("supplier_name"), color = Navy, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                            Text("Deliver to ${o.txt("location_name")}" + (o.txt("expected_date").takeIf { it.isNotBlank() }?.let { " by " + prettyDate(it) } ?: ""), color = Muted2, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(formatRupees(o.optLong("total_paise")), color = Navy, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(8.dp))
                    StatusPill(status)
                    Text(look.hint, color = Muted2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                    if (status == "rejected" && o.txt("decision_note").isNotBlank()) {
                        Surface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(12.dp), color = Danger.copy(alpha = 0.08f)) {
                            Text("Super admin said: " + o.txt("decision_note"), color = Danger, modifier = Modifier.padding(10.dp))
                        }
                    }
                    o.txt("notes").takeIf { it.isNotBlank() }?.let { Text("Note: $it", color = Navy, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
                }
            }
            item { OrderTimeline(o, bills) }
            item {
                RoyalPanel("Books (${lines.count { it.optInt("quantity") > 0 }})", icon = Icons.Filled.Inventory2) {
                    lines.forEach { l -> OrderLineRow(l) }
                }
            }
            if (bills.isNotEmpty()) item {
                RoyalPanel("Deliveries and bills", icon = Icons.AutoMirrored.Filled.ReceiptLong) {
                    bills.forEach { b ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${b.txt("grn_label")} • bill ${b.txt("bill_no")}", color = Navy, fontWeight = FontWeight.SemiBold)
                                    Text(prettyDate(b.txt("bill_date")) + " • by " + b.txt("created_by_name"), color = Muted2, style = MaterialTheme.typography.labelSmall)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(formatRupees(b.optLong("amount_paise")), color = Navy, fontWeight = FontWeight.Bold)
                                    val due = b.optLong("due_paise")
                                    Text(if (due <= 0) "Paid" else "${formatRupees(due)} due", color = if (due <= 0) Success else Saffron, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IconPill(Icons.Filled.Share, "3 copies (PDF)") {
                                    runCatching { PurchasePdf.share(context, PurchasePdf.grnPdf(context, d, b), b.txt("grn_label") + " " + o.txt("supplier_name")) }
                                        .onFailure { session.message = "Could not make the PDF: ${it.message}" }
                                }
                                if (buyer && b.optLong("due_paise") > 0) IconPill(Icons.Filled.Payments, "Pay", Success) { onPay(o.optString("supplier_id"), b.optString("id")) }
                            }
                        }
                    }
                }
            }
        }
        // Actions for this step.
        Surface(color = Color.White, shadowElevation = 10.dp, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val busy = session.busy
                when {
                    status == "pending" && approver -> {
                        IconPill(Icons.Filled.Cancel, "Reject", Danger, enabled = !busy) { ask = "reject" }
                        Spacer(Modifier.weight(1f))
                        GoldPill("Approve", Icons.Filled.Verified, enabled = !busy) { act("/purchase-orders/decide", JSONObject().put("approve", true), "${o.txt("po_label")} approved") }
                    }
                    status in setOf("draft", "rejected") && buyer -> {
                        IconPill(Icons.Filled.Cancel, "Cancel", Muted2, enabled = !busy) { ask = "cancel" }
                        IconPill(Icons.Filled.Edit, "Edit", enabled = !busy) { onEdit(d) }
                        Spacer(Modifier.weight(1f))
                        if (status == "draft") GoldPill("Send for approval", Icons.AutoMirrored.Filled.Send, enabled = !busy) {
                            act("/purchase-orders/submit", JSONObject(), "Sent to the super admin for approval")
                        }
                    }
                    status == "pending" -> {
                        Icon(Icons.Filled.HourglassTop, contentDescription = null, tint = Saffron)
                        Text("Waiting for the super admin", color = Navy, modifier = Modifier.weight(1f))
                        if (buyer) IconPill(Icons.Filled.Cancel, "Cancel", Muted2, enabled = !busy) { ask = "cancel" }
                    }
                    status in setOf("approved", "receiving") -> {
                        IconPill(Icons.Filled.Share, "Order PDF") {
                            runCatching { PurchasePdf.share(context, PurchasePdf.orderPdf(context, d), o.txt("po_label") + " from BBT Tirupati") }
                                .onFailure { session.message = "Could not make the PDF: ${it.message}" }
                        }
                        if (buyer && status == "approved") IconPill(Icons.Filled.Cancel, "Cancel", Muted2, enabled = !busy) { ask = "cancel" }
                        if (buyer && status == "receiving") IconPill(Icons.Filled.CheckCircle, "Close", Muted2, enabled = !busy) { ask = "close" }
                        Spacer(Modifier.weight(1f))
                        if (buyer) GoldPill("Receive", Icons.Filled.LocalShipping, enabled = !busy) { onReceive(d) }
                    }
                    status in setOf("received", "closed") -> {
                        IconPill(Icons.Filled.Share, "Order PDF") {
                            runCatching { PurchasePdf.share(context, PurchasePdf.orderPdf(context, d), o.txt("po_label")) }
                        }
                        Spacer(Modifier.weight(1f))
                        val due = bills.sumOf { it.optLong("due_paise") }
                        Text(if (due > 0) "${formatRupees(due)} still to pay" else "Fully paid", color = if (due > 0) Saffron else Success, fontWeight = FontWeight.Bold)
                    }
                    else -> Text(look.hint, color = Muted2, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    ask?.let { kind ->
        var note by remember(kind) { mutableStateOf("") }
        val (kicker, title, confirm) = when (kind) {
            "reject" -> Triple("Send back", "Why are you rejecting it?", "Reject")
            "close" -> Triple("Finish order", "Why will the rest not come?", "Close order")
            else -> Triple("Cancel order", "Cancel this order?", "Cancel order")
        }
        RoyalDialog(kicker, title, onDismiss = { ask = null }, confirm = confirm, confirmEnabled = kind == "cancel" || note.isNotBlank(), dismiss = "Back", onConfirm = {
            when (kind) {
                "reject" -> act("/purchase-orders/decide", JSONObject().put("approve", false).put("note", note.trim()), "Order sent back to the BBT admin")
                "close" -> act("/purchase-orders/close", JSONObject().put("note", note.trim()), "Order closed")
                else -> act("/purchase-orders/cancel", JSONObject().put("note", note.trim()), "Order cancelled")
            }
            ask = null
        }) {
            RoyalField(note, { note = it }, if (kind == "cancel") "Reason (optional)" else "Reason", singleLine = false)
        }
    }
}

@Composable
private fun OrderLineRow(l: JSONObject) {
    val q = l.optInt("quantity"); val got = l.optInt("received_qty"); val bad = l.optInt("damaged_qty")
    val progress by animateFloatAsState(if (q > 0) (got.toFloat() / q).coerceIn(0f, 1f) else 1f, tween(700), label = "lineProgress")
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookTile(l.txt("title"), l.txt("language"), 34.dp)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(l.txt("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${l.txt("language")} • ${l.txt("sku")} • ${formatRupees(l.optLong("unit_cost_paise"))} each", color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(if (q == 0) "Not ordered" else "$q ordered", color = if (q == 0) Saffron else Navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                if (got > 0 || bad > 0) Text("$got arrived" + if (bad > 0) " • $bad damaged" else "", color = if (bad > 0) Danger else Success, style = MaterialTheme.typography.labelSmall)
            }
        }
        if (q > 0 && got > 0) Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)).background(GoldSoft.copy(alpha = 0.5f))) {
            Box(Modifier.fillMaxWidth(progress).height(5.dp).clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Success, Color(0xFF5CC68A)))))
        }
    }
}

/** The order's story so far: created, sent, approved / rejected, deliveries, finished. */
@Composable
private fun OrderTimeline(o: JSONObject, bills: List<JSONObject>) {
    val status = o.optString("status")
    val steps = buildList {
        add(Triple("Created by ${o.txt("created_by_name")}", prettyDate(o.txt("created_at")), true))
        add(Triple(if (o.txt("submitted_at").isNotBlank()) "Sent for approval by ${o.txt("submitted_by_name")}" else "Send for approval", o.txt("submitted_at").takeIf { it.isNotBlank() }?.let(::prettyDate) ?: "", o.txt("submitted_at").isNotBlank()))
        when {
            status == "rejected" -> add(Triple("Rejected by ${o.txt("decided_by_name")}", prettyDate(o.txt("decided_at")), true))
            o.txt("decided_at").isNotBlank() -> add(Triple("Approved by ${o.txt("decided_by_name")}", prettyDate(o.txt("decided_at")), true))
            else -> add(Triple("Super admin approves", "", false))
        }
        if (bills.isEmpty()) add(Triple("Books arrive", "", false))
        bills.forEach { add(Triple("Received ${it.txt("grn_label")} (bill ${it.txt("bill_no")})", prettyDate(it.txt("created_at")), true)) }
        when (status) {
            "received" -> add(Triple("All books received", "", true))
            "closed" -> add(Triple("Closed: ${o.txt("close_note")}", prettyDate(o.txt("closed_at")), true))
            "cancelled" -> add(Triple("Cancelled" + (o.txt("close_note").takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""), prettyDate(o.txt("closed_at")), true))
            else -> {}
        }
    }
    RoyalPanel("Progress", icon = Icons.Filled.HourglassTop) {
        steps.forEachIndexed { i, (text, date, done) ->
            Row(Modifier.fillMaxWidth().staggerIn(i, 70), verticalAlignment = Alignment.Top) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(18.dp).clip(CircleShape).background(if (done) Brush.linearGradient(listOf(Gold, Saffron)) else Brush.linearGradient(listOf(GoldSoft, GoldSoft))), contentAlignment = Alignment.Center) {
                        if (done) Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                    }
                    if (i < steps.lastIndex) Box(Modifier.width(2.dp).height(22.dp).background(if (done) Gold else GoldSoft))
                }
                Column(Modifier.padding(start = 10.dp)) {
                    Text(text, color = if (done) Navy else Muted2, fontWeight = if (done) FontWeight.SemiBold else FontWeight.Normal, style = MaterialTheme.typography.bodyMedium)
                    if (date.isNotBlank()) Text(date, color = Muted2, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Order editor

private class EditLine(val bookId: String, val title: String, val language: String, val sku: String, qty: Int, cost: String) {
    var qty by mutableStateOf(qty)
    var cost by mutableStateOf(cost)
}

private fun rupeesText(paise: Long): String = if (paise <= 0) "" else (paise / 100.0).toString().removeSuffix(".0")

@Composable
private fun OrderEditor(
    session: LiveSession, existing: JSONObject?, presetSupplier: String?, suppliers: List<JSONObject>,
    run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject,
    onBack: () -> Unit, onSaved: (String) -> Unit
) {
    val o = existing?.optJSONObject("order")
    val godowns = session.directory.filter { it.optString("kind") == "godown" }
    var supplierId by remember { mutableStateOf(o?.optString("supplier_id") ?: presetSupplier ?: "") }
    var locationId by remember { mutableStateOf(o?.optString("location_id") ?: godowns.singleOrNull()?.optString("id") ?: "") }
    var expected by remember { mutableStateOf(o?.txt("expected_date") ?: "") }
    var notes by remember { mutableStateOf(o?.txt("notes") ?: "") }
    val lines = remember {
        mutableStateListOf<EditLine>().apply {
            existing?.optJSONArray("lines").objs().filter { it.optInt("quantity") > 0 }.forEach {
                add(EditLine(it.optString("book_id"), it.txt("title"), it.txt("language"), it.txt("sku"), it.optInt("quantity"), rupeesText(it.optLong("unit_cost_paise"))))
            }
        }
    }
    var supplierBooks by remember { mutableStateOf(emptyList<JSONObject>()) }
    var picking by remember { mutableStateOf(false) }
    var pickSupplier by remember { mutableStateOf(false) }
    LaunchedEffect(supplierId) {
        if (supplierId.isNotBlank()) run { supplierBooks = JSONObject(request("/suppliers/$supplierId", session.token)).optJSONArray("books").objs() }
    }
    fun addBook(b: JSONObject, cost: Long) {
        val id = b.optString("book_id").ifBlank { b.optString("id") }
        val have = lines.firstOrNull { it.bookId == id }
        if (have != null) have.qty += 1 else lines.add(EditLine(id, b.txt("title"), b.txt("language"), b.txt("sku"), 1, rupeesText(cost)))
    }
    val total = lines.sumOf { (rupeesToPaise(it.cost) ?: 0).toLong() * it.qty }
    val supplier = suppliers.firstOrNull { it.optString("id") == supplierId }
    val valid = supplierId.isNotBlank() && locationId.isNotBlank() && lines.isNotEmpty() && lines.all { it.qty > 0 && rupeesToPaise(it.cost) != null || it.cost.isBlank() }
    fun body(): JSONObject {
        val arr = JSONArray()
        lines.forEach { arr.put(JSONObject().put("bookId", it.bookId).put("quantity", it.qty).put("unitCostPaise", rupeesToPaise(it.cost) ?: 0)) }
        return JSONObject().put("requestId", newRequestId()).put("supplierId", supplierId).put("locationId", locationId)
            .put("expectedDate", expected.ifBlank { JSONObject.NULL }).put("notes", notes.trim().ifBlank { JSONObject.NULL }).put("lines", arr)
            .apply { if (o != null) put("id", o.optString("id")) }
    }

    Column(Modifier.fillMaxSize()) {
        MoreBackRow(if (o == null) "New order" else "Edit " + o.txt("po_label"), onBack, Modifier.background(Color.White).padding(horizontal = 12.dp, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                RoyalPanel("1. Who are we buying from?", icon = Icons.Filled.Storefront) {
                    Surface(Modifier.fillMaxWidth().bouncyClick { pickSupplier = true }, shape = RoundedCornerShape(14.dp), color = Color.White, border = BorderStroke(1.dp, if (supplier != null) Gold else GoldSoft)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(supplier?.txt("name") ?: "Tap to pick a supplier", color = if (supplier != null) Navy else Muted2, fontWeight = FontWeight.SemiBold)
                                supplier?.let { Text("${it.optInt("book_count")} books on their list", color = Muted2, style = MaterialTheme.typography.labelSmall) }
                            }
                            Text("Change", color = Saffron, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Deliver to", color = Muted2, style = MaterialTheme.typography.labelSmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        godowns.forEach { g -> RoyalToggle(g.txt("name"), locationId == g.optString("id")) { locationId = g.optString("id") } }
                    }
                    if (godowns.isEmpty()) Text("No godown found. Ask the super admin to add one.", color = Danger)
                    Spacer(Modifier.height(10.dp))
                    RoyalDateField("Deliver by (optional)", expected, { expected = it }, Modifier.fillMaxWidth(), clearable = true, minDate = todayIst())
                }
            }
            item {
                RoyalPanel("2. Which books, how many?", icon = Icons.Filled.Inventory2, action = {
                    if (supplierId.isNotBlank()) GoldPill("Add", Icons.Filled.Add) { picking = true }
                }) {
                    if (lines.isEmpty()) Text(if (supplierId.isBlank()) "Pick the supplier first." else "Tap Add to choose books.", color = Muted2)
                    lines.forEach { l ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(l.title, color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${l.language} • ${l.sku}", color = Muted2, style = MaterialTheme.typography.labelSmall)
                                }
                                Box(Modifier.size(32.dp).clip(CircleShape).bouncyClick { lines.remove(l) }, contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = Muted2, modifier = Modifier.size(18.dp))
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CountStepper("Copies", l.qty, min = 1) { l.qty = it }
                                Spacer(Modifier.width(10.dp))
                                RoyalField(l.cost, { v -> l.cost = v.filter { it.isDigit() || it == '.' } }, "₹ each", Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                            }
                        }
                    }
                }
            }
            item {
                RoyalPanel("3. Anything to tell the supplier?", icon = Icons.Filled.Edit) {
                    RoyalField(notes, { notes = it }, "Note (optional)", singleLine = false)
                }
            }
            item {
                RoyalCard {
                    KeyValue("Titles", "${lines.size}")
                    KeyValue("Copies", "${lines.sumOf { it.qty }}")
                    KeyValue("Order total", formatRupees(total), bold = true)
                }
            }
        }
        Surface(color = Color.White, shadowElevation = 10.dp, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = valid && !session.busy, onClick = {
                    run { val r = submit("/purchase-orders/save", body()); session.message = "Saved as draft"; onSaved(r.optString("poId")) }
                }) { Text("Save draft", color = Navy, fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.weight(1f))
                GoldPill("Save and send for approval", Icons.AutoMirrored.Filled.Send, enabled = valid && !session.busy) {
                    run {
                        val r = submit("/purchase-orders/save", body())
                        val poId = r.optString("poId")
                        submit("/purchase-orders/submit", JSONObject().put("requestId", newRequestId()).put("poId", poId))
                        session.message = "${r.optString("poLabel")} sent to the super admin for approval"
                        onSaved(poId)
                    }
                }
            }
        }
    }
    if (pickSupplier) PickerDialog("Supplier", "Pick a supplier", suppliers.filter { it.optBoolean("active", true) }, { it.txt("name") }, { "${it.optInt("book_count")} books • ${it.txt("phone")}" }, onDismiss = { pickSupplier = false }) {
        if (supplierId != it.optString("id")) { supplierId = it.optString("id") }
        pickSupplier = false
    }
    if (picking) BookPicker(session, supplierBooks, onDismiss = { picking = false }) { b, cost -> addBook(b, cost) }
}

/** − n + with a big number; tap the number to type it. */
@Composable
private fun CountStepper(label: String, value: Int, min: Int = 0, onChange: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Muted2, style = MaterialTheme.typography.labelSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(Navy.copy(alpha = 0.08f)).bouncyClick(enabled = value > min) { onChange(value - 1) }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Remove, contentDescription = "Less", tint = Navy, modifier = Modifier.size(18.dp))
            }
            androidx.compose.foundation.text.BasicTextField(
                value.toString(), { t -> t.filter { it.isDigit() }.take(6).toIntOrNull()?.let { onChange(maxOf(min, it)) } ?: onChange(min) },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.copy(color = Navy, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(52.dp)
            )
            Box(Modifier.size(34.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Gold, Saffron))).bouncyClick { onChange(value + 1) }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Add, contentDescription = "More", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Books from the supplier's list first, then the whole catalogue; tap to add. */
@Composable
private fun BookPicker(session: LiveSession, supplierBooks: List<JSONObject>, onDismiss: () -> Unit, onPick: (JSONObject, Long) -> Unit) {
    var q by remember { mutableStateOf("") }
    var added by remember { mutableIntStateOf(0) }
    val theirs = supplierBooks.map { it.optString("book_id") }.toSet()
    fun match(b: JSONObject) = q.isBlank() || listOf("title", "sku", "language").any { b.txt(it).contains(q.trim(), ignoreCase = true) }
    val fromList = supplierBooks.filter { match(it) }.take(60)
    val others = if (q.length >= 2) session.books.filter { it.optString("id") !in theirs && match(it) }.take(40) else emptyList()
    RoyalDialog("Add books", if (added > 0) "$added added" else "Tap a book to add it", onDismiss = onDismiss, dismiss = "Done") {
        RoyalSearchPill(q, "Search title or SKU", { q = it })
        if (fromList.isNotEmpty()) Text("From this supplier's list", color = Muted2, style = MaterialTheme.typography.labelSmall)
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            fromList.forEach { b -> PickRow(b.txt("title"), "${b.txt("language")} • ${b.txt("sku")} • ${formatRupees(b.optLong("cost_paise"))}") { onPick(b, b.optLong("cost_paise")); added++ } }
            if (others.isNotEmpty()) Text("Other books", color = Muted2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
            others.forEach { b -> PickRow(b.txt("title"), "${b.txt("language")} • ${b.txt("sku")}") { onPick(b, 0); added++ } }
            if (fromList.isEmpty() && others.isEmpty()) Text(if (q.length < 2) "Type 2 letters to search all books" else "No book found", color = Muted2, modifier = Modifier.padding(8.dp))
        }
    }
}

@Composable
private fun PickRow(title: String, sub: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).bouncyClick(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
        Icon(Icons.Filled.Add, contentDescription = "Add", tint = Saffron)
    }
}

@Composable
private fun PickerDialog(kicker: String, title: String, items: List<JSONObject>, name: (JSONObject) -> String, sub: (JSONObject) -> String, onDismiss: () -> Unit, onPick: (JSONObject) -> Unit) {
    var q by remember { mutableStateOf("") }
    RoyalDialog(kicker, title, onDismiss = onDismiss) {
        RoyalSearchPill(q, "Search", { q = it })
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
            items.filter { q.isBlank() || name(it).contains(q.trim(), ignoreCase = true) }.forEach { PickRow(name(it), sub(it)) { onPick(it) } }
            if (items.isEmpty()) Text("Nothing to pick yet", color = Muted2)
        }
    }
}

// ---------------------------------------------------------------- Receiving goods

private class RecvLine(val bookId: String, val title: String, val language: String, val ordered: Int, val already: Int, val cost: Long, billed: Int) {
    var billed by mutableStateOf(billed)
    var good by mutableStateOf(billed)
    var damaged by mutableStateOf(0)
    var note by mutableStateOf("")
    val remaining: Int get() = (ordered - already).coerceAtLeast(0)
}

@Composable
private fun ReceivePage(
    session: LiveSession, detail: JSONObject, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject,
    onBack: () -> Unit, onDone: () -> Unit
) {
    val context = LocalContext.current
    val o = detail.getJSONObject("order")
    var billNo by remember { mutableStateOf("") }
    var billDate by remember { mutableStateOf(todayIst().toString()) }
    var amount by remember { mutableStateOf("") }
    var amountTouched by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<JSONObject?>(null) }
    val lines = remember {
        mutableStateListOf<RecvLine>().apply {
            detail.optJSONArray("lines").objs().filter { it.optInt("quantity") > it.optInt("received_qty") }.forEach {
                val rem = it.optInt("quantity") - it.optInt("received_qty")
                add(RecvLine(it.optString("book_id"), it.txt("title"), it.txt("language"), it.optInt("quantity"), it.optInt("received_qty"), it.optLong("unit_cost_paise"), rem))
            }
        }
    }
    val computed = lines.sumOf { it.billed.toLong() * it.cost }
    LaunchedEffect(computed) { if (!amountTouched) amount = rupeesText(computed) }
    val billed = lines.sumOf { it.billed }; val good = lines.sumOf { it.good }; val damaged = lines.sumOf { it.damaged }
    val short = lines.sumOf { (it.billed - it.good - it.damaged).coerceAtLeast(0) }
    val valid = billNo.isNotBlank() && billDate.length == 10 && lines.any { it.billed + it.good + it.damaged > 0 } && rupeesToPaise(amount) != null

    if (done != null) {
        val r = done!!
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            SuccessBurst()
            Text("${r.optInt("unitsAdded")} good copies added to ${o.txt("location_name")}", color = Navy, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(r.optString("grnLabel") + " • bill " + billNo, color = Muted2)
            if (r.optInt("mismatches") > 0) Text("${r.optInt("mismatches")} titles did not match the bill: it's written on the note.", color = Saffron, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(18.dp))
            GoldPill("Share 3 copies (PDF)", Icons.Filled.Share) {
                run {
                    val fresh = JSONObject(request("/purchase-orders/${o.optString("id")}", session.token))
                    val bill = fresh.optJSONArray("bills").objs().firstOrNull { it.optString("id") == r.optString("billId") } ?: return@run
                    PurchasePdf.share(context, PurchasePdf.grnPdf(context, fresh, bill), bill.txt("grn_label") + " " + o.txt("supplier_name"))
                }
            }
            TextButton(onClick = onDone) { Text("Back to the order", color = Navy) }
        }
        BackHandler { onDone() }
        return
    }

    Column(Modifier.fillMaxSize()) {
        MoreBackRow("Receive " + o.txt("po_label"), onBack, Modifier.background(Color.White).padding(horizontal = 12.dp, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                RoyalPanel("1. The supplier's bill", icon = Icons.AutoMirrored.Filled.ReceiptLong) {
                    Text("Copy these from the paper bill that came with the books.", color = Muted2, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    RoyalField(billNo, { billNo = it }, "Bill number")
                    Spacer(Modifier.height(8.dp))
                    RoyalDateField("Bill date", billDate, { billDate = it }, Modifier.fillMaxWidth(), maxDate = todayIst())
                    Spacer(Modifier.height(8.dp))
                    RoyalField(amount, { v -> amount = v.filter { it.isDigit() || it == '.' }; amountTouched = true }, "Bill total ₹", keyboard = KeyboardType.Decimal)
                    val typed = rupeesToPaise(amount)?.toLong()
                    if (typed != null && typed != computed) Text("Counted value is ${formatRupees(computed)}. Check the bill.", color = Saffron, style = MaterialTheme.typography.labelSmall)
                }
            }
            item {
                RoyalPanel("2. Count the books", icon = Icons.Filled.Inventory2, action = { IconPill(Icons.Filled.Add, "Not ordered") { picking = true } }) {
                    Text("On bill = what the bill says. Good = copies you counted in good condition. Damaged = torn / wet copies (not added to stock).", color = Muted2, style = MaterialTheme.typography.bodySmall)
                    lines.forEach { l -> RecvLineRow(l) }
                    if (lines.isEmpty()) Text("Everything on this order has arrived. Use Not ordered for extra books.", color = Muted2)
                }
            }
            item {
                RoyalPanel("3. Check", icon = Icons.Filled.CheckCircle) {
                    KeyValue("On the bill", "$billed copies")
                    KeyValue("Good, going into stock", "$good copies", Success, bold = true)
                    if (damaged > 0) KeyValue("Damaged", "$damaged copies", Danger)
                    if (short > 0) KeyValue("Missing (on bill, not in the box)", "$short copies", Danger)
                    if (good > billed) KeyValue("More than the bill", "${good - billed} copies", Saffron)
                    Spacer(Modifier.height(6.dp))
                    RoyalField(notes, { notes = it }, "Note for this delivery (optional)", singleLine = false)
                }
            }
        }
        Surface(color = Color.White, shadowElevation = 10.dp, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("$good into stock", color = Navy, fontWeight = FontWeight.Bold)
                    Text("Bill " + (rupeesToPaise(amount)?.let { formatRupees(it) } ?: "?"), color = Muted2, style = MaterialTheme.typography.labelSmall)
                }
                GoldPill("Save delivery", Icons.Filled.CheckCircle, enabled = valid && !session.busy) {
                    val arr = JSONArray()
                    lines.filter { it.billed + it.good + it.damaged > 0 }.forEach { l ->
                        arr.put(JSONObject().put("bookId", l.bookId).put("billedQty", l.billed).put("receivedQty", l.good).put("damagedQty", l.damaged)
                            .put("unitCostPaise", l.cost).put("note", l.note.trim().ifBlank { JSONObject.NULL }))
                    }
                    run {
                        done = submit("/purchase-orders/receive", JSONObject().put("requestId", newRequestId()).put("poId", o.optString("id"))
                            .put("billNo", billNo.trim()).put("billDate", billDate).put("amountPaise", rupeesToPaise(amount) ?: 0)
                            .put("notes", notes.trim().ifBlank { JSONObject.NULL }).put("lines", arr))
                        session.message = "Delivery saved"
                    }
                }
            }
        }
    }
    if (picking) BookPicker(session, emptyList(), onDismiss = { picking = false }) { b, _ ->
        val id = b.optString("id")
        if (lines.none { it.bookId == id }) lines.add(RecvLine(id, b.txt("title"), b.txt("language"), 0, 0, 0, 1))
    }
}

@Composable
private fun RecvLineRow(l: RecvLine) {
    val off = l.billed != l.good || l.damaged > 0
    Surface(
        Modifier.fillMaxWidth().padding(vertical = 5.dp), shape = RoundedCornerShape(16.dp),
        color = if (off) Saffron.copy(alpha = 0.06f) else Color.White, border = BorderStroke(0.8.dp, if (off) Saffron.copy(alpha = 0.5f) else GoldSoft)
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(l.title, color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (l.ordered == 0) "${l.language} • not on the order" else "${l.language} • ordered ${l.ordered}" + if (l.already > 0) ", ${l.already} came before" else "",
                color = if (l.ordered == 0) Saffron else Muted2, style = MaterialTheme.typography.labelSmall)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                CountStepper("On bill", l.billed) { v -> if (l.good == l.billed - l.damaged) l.good = (v - l.damaged).coerceAtLeast(0); l.billed = v }
                CountStepper("Good", l.good) { l.good = it }
                CountStepper("Damaged", l.damaged) { v -> if (l.good + l.damaged == l.billed) l.good = (l.billed - v).coerceAtLeast(0); l.damaged = v }
            }
            AnimatedVisibility(off, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column {
                    val missing = l.billed - l.good - l.damaged
                    Text(
                        buildList {
                            if (missing > 0) add("$missing missing")
                            if (l.damaged > 0) add("${l.damaged} damaged")
                            if (missing < 0) add("${-missing} extra")
                        }.joinToString(" • "),
                        color = Danger, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)
                    )
                    RoyalField(l.note, { l.note = it }, "What happened? (optional)")
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Suppliers

@Composable
private fun SuppliersList(suppliers: List<JSONObject>, buyer: Boolean, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = suppliers.filter { s -> query.isBlank() || listOf("name", "phone", "contact_person").any { s.txt(it).contains(query.trim(), ignoreCase = true) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            MoreHero("Suppliers", suppliers.count { it.optBoolean("active", true) }.toLong(), "active",
                action = if (buyer) "Add" else null, actionIcon = Icons.Filled.Add, onAction = onAdd,
                figures = listOf(
                    HeroFigure(0, "owed", formatRupees(suppliers.sumOf { it.optLong("due_paise") })),
                    HeroFigure(suppliers.sumOf { it.optInt("open_orders") }.toLong(), "open orders")
                ))
        }
        item { RoyalSearchPill(query, "Search supplier, phone", { query = it }) }
        if (shown.isEmpty()) item { RoyalEmpty(Icons.Filled.Storefront, if (suppliers.isEmpty()) "No suppliers yet. Tap Add." else "No supplier found") }
        items(shown, key = { it.optString("id") }) { s ->
            RoyalCard(onClick = { onOpen(s.optString("id")) }, padding = 12) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RingAvatar(s.txt("name"), 42.dp)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(s.txt("name"), color = if (s.optBoolean("active", true)) Navy else Muted2, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            textDecoration = if (s.optBoolean("active", true)) null else TextDecoration.LineThrough)
                        Text(listOf(s.txt("phone"), "${s.optInt("book_count")} books", "${s.optInt("open_orders")} open orders").filter { it.isNotBlank() }.joinToString(" • "),
                            color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                    val due = s.optLong("due_paise")
                    Column(horizontalAlignment = Alignment.End) {
                        Text(formatRupees(due), color = if (due > 0) Saffron else Success, fontWeight = FontWeight.Bold)
                        Text(if (due > 0) "to pay" else "nothing due", color = Muted2, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun SupplierPage(
    session: LiveSession, id: String, buyer: Boolean, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, reloadKey: Int,
    onBack: () -> Unit, onEdit: (JSONObject) -> Unit, onOrder: (String) -> Unit, onNewOrder: () -> Unit, onPay: (String?) -> Unit, onChanged: () -> Unit
) {
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var local by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var voiding by remember { mutableStateOf<JSONObject?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(id, reloadKey, local) { run { detail = JSONObject(request("/suppliers/$id", session.token)) } }
    val d = detail
    Column(Modifier.fillMaxSize()) {
        MoreBackRow(d?.optJSONObject("supplier")?.txt("name") ?: "Supplier", onBack, Modifier.background(Color.White).padding(horizontal = 12.dp, vertical = 8.dp), trailing = {
            if (buyer && d != null) IconPill(Icons.Filled.Edit, "Edit") { onEdit(d.getJSONObject("supplier")) }
        })
        if (d == null) { Text("Loading…", color = Muted2, modifier = Modifier.padding(24.dp)); return@Column }
        val s = d.getJSONObject("supplier")
        val bills = d.optJSONArray("bills").objs()
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                RoyalHero("Owed to ${s.txt("name")}", formatRupees(s.optLong("due_paise")),
                    sub = if (s.optBoolean("active", true)) null else "Switched off: no new orders",
                    figures = listOf("Billed" to formatRupees(s.optLong("billed_paise")), "Paid" to formatRupees(s.optLong("paid_paise")), "On order" to formatRupees(s.optLong("open_order_paise"))))
            }
            if (buyer) item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GoldPill("New order", Icons.Filled.Add, Modifier.weight(1f), enabled = s.optBoolean("active", true), onClick = onNewOrder)
                    GoldPill("Record payment", Icons.Filled.Payments, Modifier.weight(1f)) { onPay(null) }
                }
            }
            item { RoyalSegmented(listOf("Details", "Books ${d.optJSONArray("books")?.length() ?: 0}", "Bills", "Payments"), tab, { tab = it }) }
            when (tab) {
                0 -> item {
                    RoyalPanel("Contact and bank", icon = Icons.Filled.AccountBalance) {
                        listOf("Contact" to s.txt("contact_person"), "Phone" to s.txt("phone"), "Email" to s.txt("email"), "GSTIN" to s.txt("gstin"), "Address" to s.txt("address"),
                            "Account name" to s.txt("bank_account_name"), "Account no." to s.txt("bank_account_number"), "IFSC" to s.txt("bank_ifsc"), "Bank" to s.txt("bank_name"),
                            "UPI" to s.txt("upi_id"), "Notes" to s.txt("notes")).filter { it.second.isNotBlank() }.forEach { (k, v) -> KeyValue(k, v) }
                        if (s.txt("bank_account_number").isBlank() && s.txt("upi_id").isBlank()) Text("No bank details yet: tap Edit to add them.", color = Saffron, style = MaterialTheme.typography.bodySmall)
                    }
                }
                1 -> {
                    item {
                        RoyalPanel("Books they supply", icon = Icons.Filled.Inventory2, action = { if (buyer) GoldPill("Add", Icons.Filled.Add) { adding = true } }) {
                            val books = d.optJSONArray("books").objs()
                            if (books.isEmpty()) Text("No books yet. Books are also added here when you order them.", color = Muted2)
                            books.forEach { b ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(b.txt("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${b.txt("language")} • ${b.txt("sku")} • ${b.optInt("stock_qty")} in stock", color = Muted2, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Text(formatRupees(b.optLong("cost_paise")), color = Navy, fontWeight = FontWeight.Bold)
                                    if (buyer) Box(Modifier.size(32.dp).clip(CircleShape).bouncyClick {
                                        run {
                                            submit("/suppliers/books/remove", JSONObject().put("requestId", newRequestId()).put("supplierId", id).put("bookId", b.optString("book_id")))
                                            local++
                                        }
                                    }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = Muted2, modifier = Modifier.size(18.dp)) }
                                }
                            }
                        }
                    }
                }
                2 -> {
                    if (bills.isEmpty()) item { RoyalEmpty(Icons.AutoMirrored.Filled.ReceiptLong, "No bills yet") }
                    items(bills, key = { it.optString("id") }) { b ->
                        RoyalCard(padding = 12) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Bill ${b.txt("bill_no")} • ${b.txt("grn_label")}", color = Navy, fontWeight = FontWeight.SemiBold)
                                    Text(prettyDate(b.txt("bill_date")) + " • " + b.txt("po_label"), color = Muted2, style = MaterialTheme.typography.labelSmall)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(formatRupees(b.optLong("amount_paise")), color = Navy, fontWeight = FontWeight.Bold)
                                    val due = b.optLong("due_paise")
                                    Text(if (due <= 0) "Paid" else "${formatRupees(due)} due", color = if (due <= 0) Success else Saffron, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IconPill(Icons.AutoMirrored.Filled.ReceiptLong, "Open order") { onOrder(b.optString("po_id")) }
                                if (buyer && b.optLong("due_paise") > 0) IconPill(Icons.Filled.Payments, "Pay", Success) { onPay(b.optString("id")) }
                            }
                        }
                    }
                    val orders = d.optJSONArray("orders").objs().filter { it.optString("status") !in setOf("received", "closed", "cancelled") }
                    if (orders.isNotEmpty()) {
                        item { SectionHeader("Open orders") }
                        items(orders, key = { "o" + it.optString("id") }) { o -> OrderCard(o) { onOrder(o.optString("id")) } }
                    }
                }
                else -> {
                    val list = d.optJSONArray("payments").objs()
                    if (list.isEmpty()) item { RoyalEmpty(Icons.Filled.Payments, "No payments yet") }
                    items(list, key = { it.optString("id") }) { p -> PaymentRow(p, showSupplier = false, canVoid = buyer) { voiding = p } }
                }
            }
        }
    }
    if (adding && d != null) BookPicker(session, emptyList(), onDismiss = { adding = false; local++ }) { b, _ ->
        run { submit("/suppliers/books", JSONObject().put("requestId", newRequestId()).put("supplierId", id).put("lines", JSONArray().put(JSONObject().put("bookId", b.optString("id"))))) }
    }
    voiding?.let { p ->
        var reason by remember { mutableStateOf("") }
        RoyalDialog("Cancel payment", formatRupees(p.optLong("amount_paise")) + " on " + prettyDate(p.txt("paid_on")), onDismiss = { voiding = null }, confirm = "Cancel payment", confirmEnabled = reason.isNotBlank(), dismiss = "Back", onConfirm = {
            run {
                submit("/supplier-payments/void", JSONObject().put("requestId", newRequestId()).put("paymentId", p.optString("id")).put("reason", reason.trim()))
                session.message = "Payment cancelled"
                voiding = null; local++; onChanged()
            }
        }) {
            Text("Use this only for a wrong entry. It stays in the list, crossed out.", color = Muted2, style = MaterialTheme.typography.bodySmall)
            RoyalField(reason, { reason = it }, "Why?")
        }
    }
}

@Composable
private fun PaymentRow(p: JSONObject, showSupplier: Boolean, canVoid: Boolean, onVoid: () -> Unit) {
    val voided = p.txt("voided_at").isNotBlank()
    RoyalCard(padding = 12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(if (voided) Muted2.copy(alpha = 0.15f) else Success.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(if (p.optString("source") == "razorpayx") Icons.Filled.AccountBalance else Icons.Filled.Payments, contentDescription = null, tint = if (voided) Muted2 else Success, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text((if (showSupplier) p.txt("supplier_name") + " • " else "") + methodLabel(p.optString("method")), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(prettyDate(p.txt("paid_on")), p.txt("reference"), p.txt("bill_no").takeIf { it.isNotBlank() }?.let { "bill $it" } ?: "").filter { it.isNotBlank() }.joinToString(" • "),
                    color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                if (voided) Text("Cancelled: " + p.txt("void_reason"), color = Danger, style = MaterialTheme.typography.labelSmall)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(formatRupees(p.optLong("amount_paise")), color = if (voided) Muted2 else Navy, fontWeight = FontWeight.Bold,
                    textDecoration = if (voided) TextDecoration.LineThrough else null)
                if (canVoid && !voided) Text("Cancel", color = Muted2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.bouncyClick(onClick = onVoid).padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun SupplierDialog(s: JSONObject, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    val fields = listOf(
        "name" to "Supplier name", "contact_person" to "Contact person", "phone" to "Phone", "email" to "Email", "gstin" to "GSTIN (optional)",
        "address" to "Address", "bank_account_name" to "Account holder name", "bank_account_number" to "Account number",
        "bank_ifsc" to "IFSC (like HDFC0001234)", "bank_name" to "Bank name", "upi_id" to "UPI ID (optional)", "notes" to "Notes"
    )
    val keys = mapOf("contact_person" to "contactPerson", "bank_account_name" to "bankAccountName", "bank_account_number" to "bankAccountNumber",
        "bank_ifsc" to "bankIfsc", "bank_name" to "bankName", "upi_id" to "upiId")
    val values = remember { mutableStateListOf(*fields.map { s.txt(it.first) }.toTypedArray()) }
    var active by remember { mutableStateOf(s.optBoolean("active", true)) }
    val ifsc = values[fields.indexOfFirst { it.first == "bank_ifsc" }].trim()
    val ifscOk = ifsc.isEmpty() || Regex("^[A-Za-z]{4}0[A-Za-z0-9]{6}$").matches(ifsc)
    RoyalDialog(if (s.has("id")) "Edit supplier" else "New supplier", values[0].ifBlank { "Who sends us books?" }, onDismiss = onDismiss,
        confirm = "Save", confirmEnabled = values[0].isNotBlank() && ifscOk, onConfirm = {
            val body = JSONObject().put("name", values[0].trim()).put("active", active)
            fields.drop(1).forEachIndexed { i, (k, _) -> body.put(keys[k] ?: k, values[i + 1].trim().let { if (k == "bank_ifsc") it.uppercase() else it }) }
            if (s.has("id")) body.put("id", s.optString("id"))
            onSave(body)
        }) {
        fields.forEachIndexed { i, (k, label) ->
            if (k == "bank_account_name") Text("Bank details (for paying them)", color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            RoyalField(values[i], { values[i] = it }, label, keyboard = when (k) { "phone" -> KeyboardType.Phone; "email" -> KeyboardType.Email; "bank_account_number" -> KeyboardType.Number; else -> KeyboardType.Text },
                singleLine = k != "address" && k != "notes")
            if (k == "bank_ifsc" && !ifscOk) Text("IFSC has 11 letters: 4 letters, 0, then 6 letters or numbers", color = Danger, style = MaterialTheme.typography.labelSmall)
        }
        if (s.has("id")) RoyalSwitchRow("Active", "Switched-off suppliers can't get new orders", active) { active = it }
    }
}

// ---------------------------------------------------------------- Payments

@Composable
private fun MoneyList(
    session: LiveSession, suppliers: List<JSONObject>, payments: List<JSONObject>, payouts: List<JSONObject>, buyer: Boolean,
    run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, onPay: (String) -> Unit, onChanged: () -> Unit
) {
    var matching by remember { mutableStateOf<JSONObject?>(null) }
    val toMatch = payouts.filter { it.optString("status") == "processed" && it.txt("payment_id").isBlank() && !it.optBoolean("ignored") }
    val owed = suppliers.filter { it.optLong("due_paise") > 0 }.sortedByDescending { it.optLong("due_paise") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            RoyalHero("Still to pay", formatRupees(owed.sumOf { it.optLong("due_paise") }),
                sub = "${owed.size} suppliers waiting • paid so far ${formatRupees(session.purchasing?.optLong("paid_paise") ?: 0)}")
        }
        if (toMatch.isNotEmpty()) {
            item { SectionHeader("Bank payments to match (${toMatch.size})") }
            item { Text("RazorpayX told us money left the BBT account. Say which supplier it was for.", color = Muted2, style = MaterialTheme.typography.bodySmall) }
            items(toMatch, key = { "x" + it.optString("payout_id") }) { p ->
                RoyalCard(padding = 12) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(formatRupees(p.optLong("amount_paise")) + " • " + p.txt("mode").uppercase(), color = Navy, fontWeight = FontWeight.Bold)
                            Text(listOf(p.txt("beneficiary"), p.txt("utr"), prettyDate(p.txt("received_at"))).filter { it.isNotBlank() }.joinToString(" • "), color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        if (buyer) GoldPill("Match") { matching = p }
                    }
                }
            }
        }
        if (owed.isNotEmpty()) {
            item { SectionHeader("Who we owe") }
            items(owed, key = { "d" + it.optString("id") }) { s ->
                RoyalCard(padding = 12) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RingAvatar(s.txt("name"), 36.dp)
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(s.txt("name"), color = Navy, fontWeight = FontWeight.SemiBold)
                            Text("Billed ${formatRupees(s.optLong("billed_paise"))} • paid ${formatRupees(s.optLong("paid_paise"))}", color = Muted2, style = MaterialTheme.typography.labelSmall)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(formatRupees(s.optLong("due_paise")), color = Saffron, fontWeight = FontWeight.Bold)
                            if (buyer) Text("Pay", color = Success, fontWeight = FontWeight.Bold, modifier = Modifier.bouncyClick { onPay(s.optString("id")) }.padding(top = 2.dp))
                        }
                    }
                }
            }
        }
        item { SectionHeader("Recent payments") }
        if (payments.isEmpty()) item { RoyalEmpty(Icons.Filled.Payments, "No payments yet") }
        items(payments.take(60), key = { "p" + it.optString("id") }) { p -> PaymentRow(p, showSupplier = true, canVoid = false) {} }
    }
    matching?.let { p ->
        PickerDialog("Match payment", formatRupees(p.optLong("amount_paise")) + " went to…", suppliers, { it.txt("name") }, { "${formatRupees(it.optLong("due_paise"))} due" }, onDismiss = { matching = null }) { s ->
            run {
                submit("/bank-payouts/match", JSONObject().put("requestId", newRequestId()).put("payoutId", p.optString("payout_id")).put("supplierId", s.optString("id")))
                session.message = "Payment linked to ${s.txt("name")}"
                matching = null; onChanged()
            }
        }
    }
}

@Composable
private fun PayDialog(detail: JSONObject, preBill: String?, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    val s = detail.getJSONObject("supplier")
    val bills = detail.optJSONArray("bills").objs().filter { it.optLong("due_paise") > 0 }
    var billId by remember { mutableStateOf(preBill?.takeIf { id -> bills.any { it.optString("id") == id } }) }
    val bill = bills.firstOrNull { it.optString("id") == billId }
    val due = bill?.optLong("due_paise") ?: s.optLong("due_paise")
    var amount by remember(billId) { mutableStateOf(rupeesText(due)) }
    var paidOn by remember { mutableStateOf(todayIst().toString()) }
    var method by remember { mutableStateOf("bank_transfer") }
    var reference by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var advance by remember { mutableStateOf(false) }
    val paise = rupeesToPaise(amount)?.toLong()
    val over = paise != null && paise > due
    val needsRef = method != "cash"
    val ok = paise != null && paise > 0 && (!over || advance) && (!needsRef || reference.isNotBlank())
    RoyalDialog("Pay supplier", s.txt("name"), onDismiss = onDismiss, confirm = "Save payment", confirmEnabled = ok, onConfirm = {
        onSave(JSONObject().put("supplierId", s.optString("id")).put("billId", billId ?: JSONObject.NULL).put("amountPaise", paise).put("paidOn", paidOn)
            .put("method", method).put("reference", reference.trim().ifBlank { JSONObject.NULL }).put("notes", notes.trim().ifBlank { JSONObject.NULL }).put("advance", advance))
    }) {
        Text("${formatRupees(s.optLong("due_paise"))} due in total", color = Navy, fontWeight = FontWeight.SemiBold)
        if (bills.isNotEmpty()) {
            Text("For which bill?", color = Muted2, style = MaterialTheme.typography.labelSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoyalToggle("Any", billId == null) { billId = null }
                bills.forEach { b -> RoyalToggle("${b.txt("bill_no")} • ${formatRupees(b.optLong("due_paise"))}", billId == b.optString("id")) { billId = b.optString("id") } }
            }
        }
        RoyalField(amount, { v -> amount = v.filter { it.isDigit() || it == '.' } }, "Amount ₹", keyboard = KeyboardType.Decimal)
        if (over) RoyalSwitchRow("This is an advance", "More than is due (${formatRupees(due)})", advance) { advance = it }
        RoyalDateField("Paid on", paidOn, { paidOn = it }, Modifier.fillMaxWidth(), maxDate = todayIst())
        Text("How was it paid?", color = Muted2, style = MaterialTheme.typography.labelSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            METHODS.forEach { (k, label) -> RoyalToggle(label, method == k) { method = k } }
        }
        if (needsRef) RoyalField(reference, { reference = it }, if (method == "cheque") "Cheque number" else "UTR / reference number")
        RoyalField(notes, { notes = it }, "Note (optional)")
        if (s.txt("bank_account_number").isNotBlank()) Text("Pay to: ${s.txt("bank_account_name")} • ${s.txt("bank_account_number")} • ${s.txt("bank_ifsc")}", color = Muted2, style = MaterialTheme.typography.labelSmall)
    }
}

/** Little helper icon used by the BBT admin home bar. */
internal val PurchasingIcon: ImageVector get() = Icons.Filled.LocalShipping
