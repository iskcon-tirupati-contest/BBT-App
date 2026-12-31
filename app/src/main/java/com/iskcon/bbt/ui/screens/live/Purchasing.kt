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
import androidx.compose.runtime.mutableStateMapOf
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
    data class DirectBill(val supplierId: String) : BuyPage()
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
            is BuyPage.Receive -> BillForm(session, page.detail, null, run, submit,
                onBack = { pop() }, onDone = { pop(); changed() })
            is BuyPage.DirectBill -> BillForm(session, null, page.supplierId, run, submit,
                onBack = { pop() }, onDone = { pop(); changed() })
            is BuyPage.Supplier -> SupplierPage(session, page.id, buyer, run, submit, reloadKey,
                onBack = { pop() },
                onEdit = { editSupplier = it },
                onOrder = { push(BuyPage.Order(it)) },
                onNewOrder = { push(BuyPage.EditOrder(null, page.id)) },
                onPay = { bid -> run { openPay(page.id, bid) } },
                onRecordBill = { push(BuyPage.DirectBill(page.id)) },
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
                sub = "Bills ${formatRupees(s?.optLong("billed_paise") ?: 0)} • paid ${formatRupees(s?.optLong("paid_paise") ?: 0)}" + ((s?.optLong("overdue_paise") ?: 0L).takeIf { it > 0 }?.let { " • ${formatRupees(it)} overdue" } ?: ""),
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
                                    runCatching { PurchasePdf.share(context, PurchasePdf.grnPdf(context, d.optJSONObject("supplier") ?: JSONObject(), o, b), b.txt("grn_label") + " " + o.txt("supplier_name")) }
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
                Text(lineSub(l) + " • ${formatRupees(l.optLong("unit_cost_paise"))} each" + (l.optInt("tax_rate_bps").takeIf { it > 0 }?.let { " + ${bpsText(it)}% GST" } ?: ""), color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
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

/** One order line being typed: a catalogue book (bookId) or another item typed by name (pamphlets, bags…). */
private class EditLine(val bookId: String?, val title: String, val sub: String, qty: Int, cost: String, val uom: String = "Nos", val hsn: String = "", tax: String = "") {
    /** What we know when no rate is typed: the last cost from this supplier, or the selling price. */
    var hint = ""
    var qty by mutableStateOf(qty)
    var cost by mutableStateOf(cost)
    var tax by mutableStateOf(tax) // GST %
    val key: String get() = bookId?.let { "b:$it" } ?: ("i:" + title.lowercase())
}

private fun rupeesText(paise: Long): String = if (paise <= 0) "" else (paise / 100.0).toString().removeSuffix(".0")
/** "18" or "2.5" (GST %) → basis points; blank → 0; null when it is not a sensible percent. */
private fun percentToBps(s: String): Int? {
    if (s.isBlank()) return 0
    val v = s.trim().toDoubleOrNull() ?: return null
    return if (v < 0 || v > 100) null else Math.round(v * 100).toInt()
}
private fun bpsText(bps: Int): String = if (bps <= 0) "" else (bps / 100.0).toString().removeSuffix(".0")
/** Rupees that may be negative (round off): "-0.50" → -50 paise. */
private fun signedPaise(s: String): Long? {
    val t = s.trim()
    if (t.isEmpty() || t == "-") return 0
    val neg = t.startsWith("-")
    val p = rupeesToPaise(t.removePrefix("-"))?.toLong() ?: return null
    return if (neg) -p else p
}
private fun decimalOnly(v: String) = v.filter { it.isDigit() || it == '.' }
/** The identity part of a line sent to the server. */
private fun lineJson(bookId: String?, title: String, uom: String, hsn: String): JSONObject = JSONObject().apply {
    if (bookId != null) put("bookId", bookId) else put("itemName", title)
    put("uom", uom.ifBlank { "Nos" })
    if (hsn.isNotBlank()) put("hsn", hsn)
}
private fun lineSub(l: JSONObject): String =
    if (l.txt("book_id").isNotBlank() || l.txt("bookId").isNotBlank()) listOf(l.txt("language"), l.txt("sku")).filter { it.isNotBlank() }.joinToString(" • ")
    else listOf("Other item", l.txt("uom"), l.txt("hsn").takeIf { it.isNotBlank() }?.let { "HSN $it" } ?: "").filter { it.isNotBlank() }.joinToString(" • ")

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
                add(EditLine(it.txt("book_id").ifBlank { null }, it.txt("title"), lineSub(it), it.optInt("quantity"), rupeesText(it.optLong("unit_cost_paise")),
                    it.txt("uom").ifBlank { "Nos" }, it.txt("hsn"), bpsText(it.optInt("tax_rate_bps"))))
            }
        }
    }
    var supplierBooks by remember { mutableStateOf(emptyList<JSONObject>()) }
    var picking by remember { mutableStateOf(false) }
    var addingItem by remember { mutableStateOf(false) }
    var pickSupplier by remember { mutableStateOf(false) }
    LaunchedEffect(supplierId) {
        if (supplierId.isNotBlank()) run { supplierBooks = JSONObject(request("/suppliers/$supplierId", session.token)).optJSONArray("books").objs() }
    }
    fun addBook(b: JSONObject, cost: Long) {
        val id = b.optString("book_id").ifBlank { b.optString("id") }
        val have = lines.firstOrNull { it.bookId == id }
        if (have != null) have.qty += 1 else lines.add(EditLine(id, b.txt("title"), "${b.txt("language")} • ${b.txt("sku")}", 1, rupeesText(cost)).apply {
            val price = session.books.firstOrNull { it.optString("id") == id }?.let { effectivePricePaise(it) } ?: 0
            hint = listOf(if (cost > 0) "last cost ${formatRupees(cost)}" else "", if (price > 0) "sells at ${formatRupees(price)}" else "").filter { it.isNotEmpty() }.joinToString(" • ")
        })
    }
    val total = lines.sumOf { l -> (rupeesToPaise(l.cost) ?: 0).toLong() * l.qty * (10000 + (percentToBps(l.tax) ?: 0)) / 10000 }
    val supplier = suppliers.firstOrNull { it.optString("id") == supplierId }
    val valid = supplierId.isNotBlank() && locationId.isNotBlank() && lines.isNotEmpty() &&
        lines.all { it.qty > 0 && (it.cost.isBlank() || rupeesToPaise(it.cost) != null) && percentToBps(it.tax) != null }
    fun body(): JSONObject {
        val arr = JSONArray()
        lines.forEach { arr.put(lineJson(it.bookId, it.title, it.uom, it.hsn).put("quantity", it.qty).put("unitCostPaise", if (it.cost.isBlank()) JSONObject.NULL else rupeesToPaise(it.cost) ?: 0).put("taxRateBps", percentToBps(it.tax) ?: 0)) }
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
                                supplier?.let {
                                    val days = it.optInt("plan_lead_days", -1)
                                    Text("${it.optInt("book_count")} books on their list" + if (days >= 0) " • usually $days days to arrive" else "", color = Muted2, style = MaterialTheme.typography.labelSmall)
                                }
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
                RoyalPanel("2. What, and how many?", icon = Icons.Filled.Inventory2) {
                    if (lines.isEmpty()) Text(if (supplierId.isBlank()) "Pick the supplier first." else "Add books, or other items like pamphlets or bags.", color = Muted2)
                    lines.forEach { l ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(l.title, color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(l.sub, color = if (l.bookId == null) Saffron else Muted2, style = MaterialTheme.typography.labelSmall)
                                    if (l.hint.isNotEmpty()) Text(l.hint, color = Success, style = MaterialTheme.typography.labelSmall)
                                }
                                Box(Modifier.size(32.dp).clip(CircleShape).bouncyClick { lines.remove(l) }, contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = Muted2, modifier = Modifier.size(18.dp))
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CountStepper(if (l.uom == "Nos") "Copies" else l.uom, l.qty, min = 1) { l.qty = it }
                                Spacer(Modifier.width(10.dp))
                                RoyalField(l.cost, { v -> l.cost = decimalOnly(v) }, "₹ each (optional)", Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                                Spacer(Modifier.width(8.dp))
                                RoyalField(l.tax, { v -> l.tax = decimalOnly(v) }, "GST %", Modifier.width(78.dp), keyboard = KeyboardType.Decimal)
                            }
                        }
                    }
                    if (supplierId.isNotBlank()) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GoldPill("Book", Icons.Filled.Add) { picking = true }
                        IconPill(Icons.Filled.Add, "Other item") { addingItem = true }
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
                    KeyValue("Lines", "${lines.size}")
                    KeyValue("Quantity", "${lines.sumOf { it.qty }}")
                    KeyValue("Order total (with GST)", formatRupees(total), bold = true)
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
    if (addingItem) ItemDialog(onDismiss = { addingItem = false }) { name, uom, hsn, tax, cost ->
        if (lines.none { it.bookId == null && it.title.equals(name, ignoreCase = true) }) lines.add(EditLine(null, name, "Other item • $uom", 1, cost, uom, hsn, tax))
        addingItem = false
    }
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

/** Something that is not a book: name, unit, HSN code, GST % and price. */
@Composable
private fun ItemDialog(onDismiss: () -> Unit, onAdd: (name: String, uom: String, hsn: String, tax: String, cost: String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var uom by remember { mutableStateOf("Nos") }
    var hsn by remember { mutableStateOf("") }
    var tax by remember { mutableStateOf("") }
    var cost by remember { mutableStateOf("") }
    RoyalDialog("Other item", name.ifBlank { "Pamphlets, bags, hooks…" }, onDismiss = onDismiss, confirm = "Add",
        confirmEnabled = name.isNotBlank() && percentToBps(tax) != null && (cost.isBlank() || rupeesToPaise(cost) != null),
        onConfirm = { onAdd(name.trim(), uom.trim().ifBlank { "Nos" }, hsn.trim(), tax, cost) }) {
        RoyalField(name, { name = it }, "What is it? (as on the bill)")
        Text("Counted in", color = Muted2, style = MaterialTheme.typography.labelSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Nos", "Dz", "Kg", "Box", "Bundle", "Ream").forEach { u -> RoyalToggle(u, uom == u) { uom = u } }
        }
        RoyalField(hsn, { v -> hsn = v.filter { it.isDigit() }.take(8) }, "HSN code (optional)", keyboard = KeyboardType.Number)
        Text("GST", color = Muted2, style = MaterialTheme.typography.labelSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("" to "None", "5" to "5%", "12" to "12%", "18" to "18%", "28" to "28%").forEach { (v, label) -> RoyalToggle(label, tax == v) { tax = v } }
        }
        RoyalField(cost, { v -> cost = decimalOnly(v) }, "₹ each (before GST)", keyboard = KeyboardType.Decimal)
    }
}

/** Books from the supplier's list first, then the whole catalogue; tap to add. */
@Composable
private fun BookPicker(session: LiveSession, supplierBooks: List<JSONObject>, onDismiss: () -> Unit, onPick: (JSONObject, Long) -> Unit) {
    var q by remember { mutableStateOf("") }
    var added by remember { mutableIntStateOf(0) }
    val theirs = supplierBooks.map { it.optString("book_id") }.toSet()
    fun match(b: JSONObject) = q.isBlank() || listOf("title", "sku", "language", "supplier_code").any { b.txt(it).contains(q.trim(), ignoreCase = true) }
    val fromList = supplierBooks.filter { match(it) }.take(60)
    // Suggested at once, also before typing.
    val others = session.books.filter { it.optString("id") !in theirs && match(it) }.take(40)
    var newBook by remember { mutableStateOf(false) }
    RoyalDialog("Add books", if (added > 0) "$added added" else "Tap a book to add it", onDismiss = onDismiss, dismiss = "Done") {
        RoyalSearchPill(q, "Search title, SKU or their code", { q = it })
        if (fromList.isNotEmpty()) Text("From this supplier's list", color = Muted2, style = MaterialTheme.typography.labelSmall)
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            fromList.forEach { b ->
                PickRow(b.txt("title"), listOf(b.txt("language"), b.txt("sku"), b.txt("supplier_code"), formatRupees(b.optLong("cost_paise"))).filter { it.isNotBlank() }.joinToString(" • ")) {
                    onPick(b, b.optLong("cost_paise")); added++
                }
            }
            if (others.isNotEmpty()) Text("Other books", color = Muted2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
            others.forEach { b -> PickRow(b.txt("title"), listOf(b.txt("language"), b.txt("sku"), effectivePricePaise(b).takeIf { it > 0 }?.let { "sells at ${formatRupees(it)}" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" • ")) { onPick(b, 0); added++ } }
            if (fromList.isEmpty() && others.isEmpty()) Text("No book found", color = Muted2, modifier = Modifier.padding(8.dp))
        }
        NewBookLink { newBook = true }
        if (newBook) NewBookFlow(session, onDismiss = { newBook = false }) { b -> onPick(b, 0); added++; newBook = false }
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

// ---------------------------------------------------------------- Receiving goods / typing a bill

private class RecvLine(
    val bookId: String?, val title: String, val sub: String, val ordered: Int, val already: Int,
    cost: String, billed: Int, tax: String, val uom: String = "Nos", val hsn: String = "", val code: String = ""
) {
    var billed by mutableStateOf(billed)
    var good by mutableStateOf(billed)
    var damaged by mutableStateOf(0)
    var note by mutableStateOf("")
    var cost by mutableStateOf(cost)
    var tax by mutableStateOf(tax)
    val key: String get() = bookId?.let { "b:$it" } ?: ("i:" + title.lowercase())
}

private val BILL_TYPES = listOf("tax_invoice" to "Tax invoice", "bill_of_supply" to "Bill of supply", "invoice" to "Plain invoice")
private class ExtraRow(label: String = "", value: String = "") { var label by mutableStateOf(label); var value by mutableStateOf(value) }

/**
 * Goods arrived with the supplier's bill. With an order ([orderDetail]) the lines come from the order;
 * without one (old bill, small buy) everything is typed and adding books to stock is a choice.
 */
@Composable
private fun BillForm(
    session: LiveSession, orderDetail: JSONObject?, directSupplierId: String?,
    run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject,
    onBack: () -> Unit, onDone: () -> Unit
) {
    val context = LocalContext.current
    val o = orderDetail?.optJSONObject("order")
    var supplier by remember { mutableStateOf(orderDetail?.optJSONObject("supplier")) }
    LaunchedEffect(directSupplierId) {
        if (directSupplierId != null) run { supplier = JSONObject(request("/suppliers/$directSupplierId", session.token)).getJSONObject("supplier") }
    }
    val godowns = session.directory.filter { it.optString("kind") == "godown" }
    var invoiceType by remember { mutableStateOf(if (supplier?.txt("gstin").isNullOrBlank()) "bill_of_supply" else "tax_invoice") }
    var billNo by remember { mutableStateOf("") }
    var billDate by remember { mutableStateOf(todayIst().toString()) }
    var receivedOn by remember { mutableStateOf(todayIst().toString()) }
    var dueDate by remember { mutableStateOf("") }
    var supplierRef by remember { mutableStateOf("") }
    var transporter by remember { mutableStateOf("") }
    var lrNo by remember { mutableStateOf("") }
    var lrDate by remember { mutableStateOf("") }
    var freightTerms by remember { mutableStateOf("") }
    var eway by remember { mutableStateOf("") }
    var irn by remember { mutableStateOf("") }
    var freight by remember { mutableStateOf("") }
    var other by remember { mutableStateOf("") }
    var roundOff by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var amountTouched by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf("") }
    var moreOpen by remember { mutableStateOf(false) }
    var addToStock by remember { mutableStateOf(false) }
    var locationId by remember { mutableStateOf(godowns.singleOrNull()?.optString("id") ?: "") }
    var picking by remember { mutableStateOf(false) }
    var addingItem by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<JSONObject?>(null) }
    val extras = remember { mutableStateListOf<ExtraRow>() }
    val lines = remember {
        mutableStateListOf<RecvLine>().apply {
            orderDetail?.optJSONArray("lines").objs().filter { it.optInt("quantity") > it.optInt("received_qty") }.forEach {
                val rem = it.optInt("quantity") - it.optInt("received_qty")
                add(RecvLine(it.txt("book_id").ifBlank { null }, it.txt("title"), lineSub(it), it.optInt("quantity"), it.optInt("received_qty"),
                    rupeesText(it.optLong("unit_cost_paise")), rem, bpsText(it.optInt("tax_rate_bps")), it.txt("uom").ifBlank { "Nos" }, it.txt("hsn"), it.txt("supplier_code")))
            }
        }
    }
    val taxed = invoiceType == "tax_invoice"
    val interState = supplier?.txt("state_code").let { it.isNullOrBlank() || it != "37" }
    val goods = lines.sumOf { it.billed.toLong() * (rupeesToPaise(it.cost) ?: 0) }
    val tax = if (!taxed) 0L else lines.sumOf { Math.round(it.billed.toLong() * (rupeesToPaise(it.cost) ?: 0) * (percentToBps(it.tax) ?: 0) / 10000.0) }
    val freightP = rupeesToPaise(freight)?.toLong() ?: 0L
    val otherP = rupeesToPaise(other)?.toLong() ?: 0L
    val roundP = signedPaise(roundOff) ?: 0L
    val computed = goods + tax + freightP + otherP + roundP
    LaunchedEffect(computed) { if (!amountTouched) amount = rupeesText(computed) }
    val terms = supplier?.optInt("payment_terms_days") ?: 0
    val autoDue = runCatching { java.time.LocalDate.parse(billDate).plusDays(terms.toLong()).toString() }.getOrDefault("")
    val billed = lines.sumOf { it.billed }; val good = lines.sumOf { it.good }; val damaged = lines.sumOf { it.damaged }
    val short = lines.sumOf { (it.billed - it.good - it.damaged).coerceAtLeast(0) }
    val needsGodown = orderDetail == null && addToStock && lines.any { it.bookId != null && it.good > 0 }
    val valid = billNo.isNotBlank() && billDate.length == 10 && lines.any { it.billed + it.good + it.damaged > 0 } && rupeesToPaise(amount) != null &&
        lines.all { (it.cost.isBlank() || rupeesToPaise(it.cost) != null) && percentToBps(it.tax) != null } &&
        signedPaise(roundOff)?.let { it in -10000..10000 } == true && (!needsGodown || locationId.isNotBlank()) && supplier != null
    val title = if (o != null) "Receive " + o.txt("po_label") else "Record a bill" + (supplier?.txt("name")?.let { " • $it" } ?: "")

    if (done != null) {
        val r = done!!
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            SuccessBurst()
            val units = r.optInt("unitsAdded")
            Text(if (units > 0) "$units good copies added to stock" else "Bill saved", color = Navy, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(r.optString("grnLabel") + " • bill " + billNo + " • " + formatRupees(r.optLong("amountPaise")), color = Muted2)
            Text("Pay by " + prettyDate(r.optString("dueDate")), color = Muted2, style = MaterialTheme.typography.bodySmall)
            if (r.optInt("mismatches") > 0) Text("${r.optInt("mismatches")} lines did not match the bill: it's written on the note.", color = Saffron, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(18.dp))
            GoldPill("Share 3 copies (PDF)", Icons.Filled.Share) {
                run {
                    val fresh = JSONObject(request("/purchase-bills/${r.optString("billId")}", session.token))
                    PurchasePdf.share(context, PurchasePdf.grnPdf(context, fresh.getJSONObject("supplier"), fresh.optJSONObject("order"), fresh.getJSONObject("bill")),
                        r.optString("grnLabel") + " " + (supplier?.txt("name") ?: ""))
                }
            }
            TextButton(onClick = onDone) { Text(if (o != null) "Back to the order" else "Back to the supplier", color = Navy) }
        }
        BackHandler { onDone() }
        return
    }

    Column(Modifier.fillMaxSize()) {
        MoreBackRow(title, onBack, Modifier.background(Color.White).padding(horizontal = 12.dp, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                RoyalPanel("1. The supplier's bill", icon = Icons.AutoMirrored.Filled.ReceiptLong) {
                    Text("Copy these from the paper bill.", color = Muted2, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    RoyalSegmented(BILL_TYPES.map { it.second }, BILL_TYPES.indexOfFirst { it.first == invoiceType }.coerceAtLeast(0), { invoiceType = BILL_TYPES[it].first })
                    Text(if (taxed) "Has GST (IGST, or CGST + SGST)." else "No GST on this bill.", color = Muted2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(8.dp))
                    RoyalField(billNo, { billNo = it }, "Bill / invoice number")
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RoyalDateField("Bill date", billDate, { billDate = it }, Modifier.weight(1f), maxDate = todayIst())
                        RoyalDateField("Checked in on", receivedOn, { receivedOn = it }, Modifier.weight(1f), maxDate = todayIst())
                    }
                    Spacer(Modifier.height(8.dp))
                    RoyalDateField(if (dueDate.isBlank()) "Pay by: ${prettyDate(autoDue)} (${if (terms == 0) "on receipt" else "$terms days"}). Tap to change" else "Pay by",
                        dueDate, { dueDate = it }, Modifier.fillMaxWidth(), clearable = true)
                    Spacer(Modifier.height(8.dp))
                    RoyalField(supplierRef, { supplierRef = it }, "Their order / delivery note no. (optional)")
                }
            }
            item {
                RoyalPanel("2. Count what arrived", icon = Icons.Filled.Inventory2, action = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconPill(Icons.Filled.Add, "Book") { picking = true }
                        IconPill(Icons.Filled.Add, "Item") { addingItem = true }
                    }
                }) {
                    Text("On bill = what the bill says. Good = counted in good condition. Damaged = torn or wet (not added to stock).", color = Muted2, style = MaterialTheme.typography.bodySmall)
                    lines.forEach { l -> RecvLineRow(l, taxed, onRemove = if (l.ordered == 0) ({ lines.remove(l); Unit }) else null) }
                    if (lines.isEmpty()) Text(if (o != null) "Everything on this order has arrived. Add any extra books or items." else "Add the books or items on the bill.", color = Muted2)
                    if (orderDetail == null) {
                        Spacer(Modifier.height(6.dp))
                        RoyalSwitchRow("Add these books to godown stock", "Leave off for old bills: those books are already counted", addToStock) { addToStock = it }
                        if (addToStock) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            godowns.forEach { g -> RoyalToggle(g.txt("name"), locationId == g.optString("id")) { locationId = g.optString("id") } }
                        }
                    }
                }
            }
            item {
                RoyalPanel("3. Transport and other details", icon = Icons.Filled.LocalShipping, action = {
                    TextButton(onClick = { moreOpen = !moreOpen }) { Text(if (moreOpen) "Hide" else "Show", color = Saffron) }
                }) {
                    if (!moreOpen) Text("Lorry receipt, freight, e-way bill and anything special on this bill (optional).", color = Muted2, style = MaterialTheme.typography.bodySmall)
                    AnimatedVisibility(moreOpen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            RoyalField(transporter, { transporter = it }, "Sent by (VRL, ARC…)")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RoyalField(lrNo, { lrNo = it }, "LR / docket no.", Modifier.weight(1f))
                                RoyalDateField("Sent on (LR date)", lrDate, { lrDate = it }, Modifier.weight(1f), clearable = true, maxDate = todayIst())
                            }
                            Text("Freight", color = Muted2, style = MaterialTheme.typography.labelSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RoyalToggle("Paid by them", freightTerms == "paid") { freightTerms = if (freightTerms == "paid") "" else "paid" }
                                RoyalToggle("We pay (to pay)", freightTerms == "to_pay") { freightTerms = if (freightTerms == "to_pay") "" else "to_pay" }
                            }
                            RoyalField(eway, { eway = it }, "e-Way bill no. (optional)")
                            RoyalField(irn, { irn = it }, "IRN (e-invoice, optional)")
                            Text("Anything else on the bill", color = Navy, fontWeight = FontWeight.SemiBold)
                            extras.forEach { x ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    RoyalField(x.label, { x.label = it }, "Name", Modifier.weight(1f))
                                    RoyalField(x.value, { x.value = it }, "Value", Modifier.weight(1.4f))
                                    Box(Modifier.size(32.dp).clip(CircleShape).bouncyClick { extras.remove(x) }, contentAlignment = Alignment.Center) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = Muted2, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            IconPill(Icons.Filled.Add, "Add a detail") { extras.add(ExtraRow()) }
                        }
                    }
                }
            }
            item {
                RoyalPanel("4. Check the total", icon = Icons.Filled.CheckCircle) {
                    KeyValue("On the bill", "$billed")
                    KeyValue("Good, going into stock", if (orderDetail == null && !addToStock) "not added (old bill)" else "${lines.filter { it.bookId != null }.sumOf { it.good }} copies", Success, bold = true)
                    if (damaged > 0) KeyValue("Damaged", "$damaged", Danger)
                    if (short > 0) KeyValue("Missing (on bill, not in the box)", "$short", Danger)
                    if (good > billed) KeyValue("More than the bill", "${good - billed}", Saffron)
                    Spacer(Modifier.height(6.dp))
                    KeyValue("Goods", formatRupees(goods))
                    if (taxed) {
                        if (interState) KeyValue("IGST", formatRupees(tax))
                        else { KeyValue("CGST", formatRupees(tax / 2)); KeyValue("SGST", formatRupees(tax - tax / 2)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RoyalField(freight, { freight = decimalOnly(it) }, "Freight ₹", Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                        RoyalField(other, { other = decimalOnly(it) }, "Other ₹", Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                        RoyalField(roundOff, { v -> roundOff = v.filterIndexed { i, ch -> ch.isDigit() || ch == '.' || (ch == '-' && i == 0) } }, "Round off", Modifier.weight(1f), keyboard = KeyboardType.Text)
                    }
                    KeyValue("Counted total", formatRupees(computed), bold = true)
                    RoyalField(amount, { v -> amount = decimalOnly(v); amountTouched = true }, "Bill total ₹ (as on the bill)", keyboard = KeyboardType.Decimal)
                    val typed = rupeesToPaise(amount)?.toLong()
                    if (typed != null && typed != computed) Text("Bill says ${formatRupees(typed)}, counted ${formatRupees(computed)}. Check rates and GST.", color = Saffron, style = MaterialTheme.typography.labelSmall)
                    RoyalField(notes, { notes = it }, "Note (optional, e.g. GST corrected to 5%)", singleLine = false)
                }
            }
        }
        Surface(color = Color.White, shadowElevation = 10.dp, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bill " + (rupeesToPaise(amount)?.let { formatRupees(it) } ?: "?"), color = Navy, fontWeight = FontWeight.Bold)
                    Text("$good counted", color = Muted2, style = MaterialTheme.typography.labelSmall)
                }
                GoldPill("Save bill", Icons.Filled.CheckCircle, enabled = valid && !session.busy) {
                    val arr = JSONArray()
                    lines.filter { it.billed + it.good + it.damaged > 0 }.forEach { l ->
                        arr.put(lineJson(l.bookId, l.title, l.uom, l.hsn).put("billedQty", l.billed).put("receivedQty", l.good).put("damagedQty", l.damaged)
                            .put("unitCostPaise", rupeesToPaise(l.cost) ?: 0).put("taxRateBps", percentToBps(l.tax) ?: 0)
                            .put("supplierCode", l.code.ifBlank { JSONObject.NULL }).put("note", l.note.trim().ifBlank { JSONObject.NULL }))
                    }
                    val ex = JSONArray()
                    extras.filter { it.label.isNotBlank() && it.value.isNotBlank() }.forEach { ex.put(JSONObject().put("label", it.label.trim()).put("value", it.value.trim())) }
                    fun opt(s: String): Any = s.trim().ifBlank { JSONObject.NULL }
                    val body = JSONObject().put("requestId", newRequestId())
                        .put("billNo", billNo.trim()).put("billDate", billDate).put("receivedOn", receivedOn).put("dueDate", opt(dueDate))
                        .put("invoiceType", invoiceType).put("supplierRef", opt(supplierRef)).put("transporter", opt(transporter)).put("lrNo", opt(lrNo))
                        .put("lrDate", opt(lrDate)).put("freightTerms", opt(freightTerms)).put("ewayBillNo", opt(eway)).put("irn", opt(irn))
                        .put("freightPaise", freightP).put("otherPaise", otherP).put("roundOffPaise", roundP)
                        .put("amountPaise", rupeesToPaise(amount) ?: 0).put("notes", opt(notes)).put("extra", ex).put("lines", arr)
                    run {
                        done = if (o != null) submit("/purchase-orders/receive", body.put("poId", o.optString("id")))
                        else submit("/purchase-bills/direct", body.put("supplierId", supplier!!.optString("id")).put("addToStock", addToStock)
                            .put("locationId", if (addToStock) locationId else JSONObject.NULL))
                        session.message = "Bill saved"
                    }
                }
            }
        }
    }
    if (picking) BookPicker(session, emptyList(), onDismiss = { picking = false }) { b, _ ->
        val id = b.optString("id")
        if (lines.none { it.bookId == id }) lines.add(RecvLine(id, b.txt("title"), "${b.txt("language")} • ${b.txt("sku")}", 0, 0, "", 1, ""))
    }
    if (addingItem) ItemDialog(onDismiss = { addingItem = false }) { name, uom, hsn, t, cost ->
        if (lines.none { it.bookId == null && it.title.equals(name, ignoreCase = true) }) lines.add(RecvLine(null, name, "Other item • $uom", 0, 0, cost, 1, t, uom, hsn))
        addingItem = false
    }
}

@Composable
private fun RecvLineRow(l: RecvLine, taxed: Boolean, onRemove: (() -> Unit)?) {
    val off = l.billed != l.good || l.damaged > 0
    Surface(
        Modifier.fillMaxWidth().padding(vertical = 5.dp), shape = RoundedCornerShape(16.dp),
        color = if (off) Saffron.copy(alpha = 0.06f) else Color.White, border = BorderStroke(0.8.dp, if (off) Saffron.copy(alpha = 0.5f) else GoldSoft)
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(l.title, color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(l.sub, if (l.ordered == 0) "not on the order" else "ordered ${l.ordered}" + if (l.already > 0) ", ${l.already} came before" else "")
                            .filter { it.isNotBlank() }.joinToString(" • "),
                        color = if (l.ordered == 0) Saffron else Muted2, style = MaterialTheme.typography.labelSmall
                    )
                }
                if (onRemove != null) Box(Modifier.size(32.dp).clip(CircleShape).bouncyClick(onClick = onRemove), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = Muted2, modifier = Modifier.size(18.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                CountStepper("On bill", l.billed) { v -> if (l.good == l.billed - l.damaged) l.good = (v - l.damaged).coerceAtLeast(0); l.billed = v }
                CountStepper("Good", l.good) { l.good = it }
                CountStepper("Damaged", l.damaged) { v -> if (l.good + l.damaged == l.billed) l.good = (l.billed - v).coerceAtLeast(0); l.damaged = v }
            }
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoyalField(l.cost, { v -> l.cost = decimalOnly(v) }, "₹ each", Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                if (taxed) RoyalField(l.tax, { v -> l.tax = decimalOnly(v) }, "GST %", Modifier.width(84.dp), keyboard = KeyboardType.Decimal)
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
    onBack: () -> Unit, onEdit: (JSONObject) -> Unit, onOrder: (String) -> Unit, onNewOrder: () -> Unit, onPay: (String?) -> Unit, onRecordBill: () -> Unit, onChanged: () -> Unit
) {
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var local by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var voiding by remember { mutableStateOf<JSONObject?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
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
            if (s.optLong("overdue_paise") > 0) item {
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = Danger.copy(alpha = 0.08f), border = BorderStroke(0.8.dp, Danger.copy(alpha = 0.4f))) {
                    Text("${formatRupees(s.optLong("overdue_paise"))} is past its pay-by date", color = Danger, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp))
                }
            }
            if (buyer) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GoldPill("New order", Icons.Filled.Add, Modifier.weight(1f), enabled = s.optBoolean("active", true), onClick = onNewOrder)
                        GoldPill("Record payment", Icons.Filled.Payments, Modifier.weight(1f)) { onPay(null) }
                    }
                    IconPill(Icons.AutoMirrored.Filled.ReceiptLong, "Record a bill without an order", enabled = s.optBoolean("active", true), onClick = onRecordBill)
                }
            }
            item { RoyalSegmented(listOf("Details", "Books ${d.optJSONArray("books")?.length() ?: 0}", "Bills", "Payments"), tab, { tab = it }) }
            when (tab) {
                0 -> {
                    item {
                        RoyalPanel("Buying from them", icon = Icons.Filled.LocalShipping) {
                            val plan = s.optInt("plan_lead_days", -1)
                            val learned = s.optInt("learned_lead_days", -1)
                            KeyValue("Usually arrives in", if (plan >= 0) "$plan days" else "not known yet", bold = true)
                            Text(
                                when {
                                    learned >= 0 -> "Learned from ${s.optInt("deliveries")} deliveries (approval → checked in)."
                                    s.optInt("lead_time_days", -1) >= 0 -> "Your estimate. The app learns the real number from deliveries."
                                    plan >= 0 -> "From the dates on their bills (sent → checked in)."
                                    else -> "Type an estimate in Edit; the app learns from deliveries."
                                }, color = Muted2, style = MaterialTheme.typography.labelSmall
                            )
                            s.optInt("transit_days", -1).takeIf { it >= 0 }?.let { KeyValue("On the road (sent → checked in)", "$it days") }
                            KeyValue("Pay within", s.optInt("payment_terms_days").let { if (it == 0) "On receipt" else "$it days" })
                            KeyValue("Supplies", when (s.txt("supplies")) { "other" -> "Other goods"; "both" -> "Books and other goods"; else -> "Books" })
                        }
                    }
                    item {
                        RoyalPanel("Contact and GST", icon = Icons.Filled.Storefront) {
                            listOf("Group" to s.txt("group_name"), "Contact" to s.txt("contact_person"), "Phone" to s.txt("phone"), "Email" to s.txt("email"),
                                "Website" to s.txt("website"), "Address" to s.txt("address"), "GSTIN" to s.txt("gstin"),
                                "State" to listOf(s.txt("state_name"), s.txt("state_code")).filter { it.isNotBlank() }.joinToString(" • "),
                                "PAN" to s.txt("pan"), "MSME" to s.txt("msme_no"), "LUT" to s.txt("lut_no")).filter { it.second.isNotBlank() }.forEach { (k, v) -> KeyValue(k, v) }
                            s.optJSONArray("extra").objs().forEach { x -> KeyValue(x.txt("label"), x.txt("value")) }
                            s.txt("notes").takeIf { it.isNotBlank() }?.let { Text(it, color = Muted2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
                        }
                    }
                    item {
                        RoyalPanel("Bank (for paying them)", icon = Icons.Filled.AccountBalance) {
                            listOf("Account name" to s.txt("bank_account_name"), "Account no." to s.txt("bank_account_number"), "IFSC" to s.txt("bank_ifsc"),
                                "Bank" to s.txt("bank_name"), "Branch" to s.txt("bank_branch"), "UPI" to s.txt("upi_id")).filter { it.second.isNotBlank() }.forEach { (k, v) -> KeyValue(k, v) }
                            if (s.txt("bank_account_number").isBlank() && s.txt("upi_id").isBlank()) Text("No bank details yet: tap Edit to add them.", color = Saffron, style = MaterialTheme.typography.bodySmall)
                            else Text("Before the first payment, check these against the paper bill.", color = Muted2, style = MaterialTheme.typography.labelSmall)
                        }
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
                                    Text(listOf(prettyDate(b.txt("bill_date")), b.txt("po_label").ifBlank { "no order" },
                                        b.txt("due_date").takeIf { it.isNotBlank() && b.optLong("due_paise") > 0 }?.let { "pay by " + prettyDate(it) } ?: "")
                                        .filter { it.isNotBlank() }.joinToString(" • "), color = Muted2, style = MaterialTheme.typography.labelSmall)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(formatRupees(b.optLong("amount_paise")), color = Navy, fontWeight = FontWeight.Bold)
                                    val due = b.optLong("due_paise")
                                    Text(when { due <= 0 -> "Paid"; b.optBoolean("overdue") -> "${formatRupees(due)} overdue"; else -> "${formatRupees(due)} due" },
                                        color = when { due <= 0 -> Success; b.optBoolean("overdue") -> Danger; else -> Saffron }, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                            Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IconPill(Icons.Filled.Share, "3 copies") {
                                    run {
                                        val r = JSONObject(request("/purchase-bills/${b.optString("id")}", session.token))
                                        PurchasePdf.share(context, PurchasePdf.grnPdf(context, r.getJSONObject("supplier"), r.optJSONObject("order"), r.getJSONObject("bill")),
                                            b.txt("grn_label") + " " + s.txt("name"))
                                    }
                                }
                                if (b.txt("po_id").isNotBlank()) IconPill(Icons.AutoMirrored.Filled.ReceiptLong, "Open order") { onOrder(b.optString("po_id")) }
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
    // One field: database column, request key, label, keyboard.
    data class F(val col: String, val key: String, val label: String, val kb: KeyboardType = KeyboardType.Text, val multi: Boolean = false)
    val sections = listOf(
        "Who they are" to listOf(
            F("name", "name", "Supplier name"), F("group_name", "groupName", "Group (e.g. Bhaktivedanta Book Trust)"),
            F("contact_person", "contactPerson", "Contact person"), F("phone", "phone", "Phone", KeyboardType.Phone),
            F("email", "email", "Email", KeyboardType.Email), F("website", "website", "Website (optional)"), F("address", "address", "Address", multi = true)
        ),
        "GST and registrations" to listOf(
            F("gstin", "gstin", "GSTIN (15 characters, optional)"), F("pan", "pan", "PAN (filled from the GSTIN)"),
            F("msme_no", "msmeNo", "MSME / Udyam no. (optional)"), F("lut_no", "lutNo", "LUT no. (optional)")
        ),
        "Bank (for paying them)" to listOf(
            F("bank_account_name", "bankAccountName", "Account holder name"), F("bank_account_number", "bankAccountNumber", "Account number", KeyboardType.Number),
            F("bank_ifsc", "bankIfsc", "IFSC (like HDFC0001234)"), F("bank_name", "bankName", "Bank name"), F("bank_branch", "bankBranch", "Branch"),
            F("upi_id", "upiId", "UPI ID (optional)")
        ),
    )
    val all = sections.flatMap { it.second }
    val values = remember { mutableStateMapOf<String, String>().apply { all.forEach { put(it.col, s.txt(it.col)) } } }
    var notes by remember { mutableStateOf(s.txt("notes")) }
    var supplies by remember { mutableStateOf(s.txt("supplies").ifBlank { "books" }) }
    var terms by remember { mutableStateOf(if (s.has("payment_terms_days")) s.optInt("payment_terms_days").toString() else "") }
    var lead by remember { mutableStateOf(s.optInt("lead_time_days", -1).takeIf { it >= 0 }?.toString() ?: "") }
    var active by remember { mutableStateOf(s.optBoolean("active", true)) }
    val extras = remember { mutableStateListOf<ExtraRow>().apply { s.optJSONArray("extra").objs().forEach { add(ExtraRow(it.txt("label"), it.txt("value"))) } } }
    val ifsc = values["bank_ifsc"].orEmpty().trim()
    val ifscOk = ifsc.isEmpty() || Regex("^[A-Za-z]{4}0[A-Za-z0-9]{6}$").matches(ifsc)
    val gstin = values["gstin"].orEmpty().trim().uppercase()
    val gstOk = gstin.isEmpty() || Regex("^\\d{2}[A-Z]{5}\\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]$").matches(gstin)
    val daysOk = listOf(terms, lead).all { it.isBlank() || (it.toIntOrNull() ?: -1) in 0..365 }
    val name = values["name"].orEmpty()
    RoyalDialog(if (s.has("id")) "Edit supplier" else "New supplier", name.ifBlank { "Who sends us goods?" }, onDismiss = onDismiss,
        confirm = "Save", confirmEnabled = name.isNotBlank() && ifscOk && gstOk && daysOk, onConfirm = {
            val body = JSONObject().put("active", active).put("supplies", supplies).put("notes", notes.trim())
            all.forEach { f -> body.put(f.key, values[f.col].orEmpty().trim().let { if (f.col in setOf("bank_ifsc", "gstin", "pan")) it.uppercase() else it }) }
            body.put("paymentTermsDays", terms.toIntOrNull() ?: 0).put("leadTimeDays", lead.toIntOrNull() ?: JSONObject.NULL)
            val ex = JSONArray()
            extras.filter { it.label.isNotBlank() && it.value.isNotBlank() }.forEach { ex.put(JSONObject().put("label", it.label.trim()).put("value", it.value.trim())) }
            body.put("extra", ex)
            if (s.has("id")) body.put("id", s.optString("id"))
            onSave(body)
        }) {
        sections.forEach { (heading, fields) ->
            Text(heading, color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            fields.forEach { f ->
                RoyalField(values[f.col].orEmpty(), { values[f.col] = it }, f.label, keyboard = f.kb, singleLine = !f.multi)
                if (f.col == "gstin" && !gstOk) Text("GSTIN has 15 characters, like 37AAATI0017P2ZL", color = Danger, style = MaterialTheme.typography.labelSmall)
                if (f.col == "gstin" && gstOk && gstin.length == 15) Text("State code ${gstin.take(2)}: " + if (gstin.take(2) == "37") "same state, CGST + SGST" else "other state, IGST", color = Muted2, style = MaterialTheme.typography.labelSmall)
                if (f.col == "bank_ifsc" && !ifscOk) Text("IFSC has 11 letters: 4 letters, 0, then 6 letters or numbers", color = Danger, style = MaterialTheme.typography.labelSmall)
            }
        }
        Text("Buying from them", color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("books" to "Books", "other" to "Other goods", "both" to "Both").forEach { (k, label) -> RoyalToggle(label, supplies == k) { supplies = k } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoyalField(terms, { v -> terms = v.filter { it.isDigit() }.take(3) }, "Pay within (days)", Modifier.weight(1f), keyboard = KeyboardType.Number)
            RoyalField(lead, { v -> lead = v.filter { it.isDigit() }.take(3) }, "Usually arrives in (days)", Modifier.weight(1f), keyboard = KeyboardType.Number)
        }
        Text("0 days = pay on receipt. Arrival days are your estimate until the app learns them from deliveries.", color = Muted2, style = MaterialTheme.typography.labelSmall)
        Text("Special details on their bills", color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
        extras.forEach { x ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RoyalField(x.label, { x.label = it }, "Name (e.g. VAT TIN)", Modifier.weight(1f))
                RoyalField(x.value, { x.value = it }, "Value", Modifier.weight(1.3f))
                Box(Modifier.size(32.dp).clip(CircleShape).bouncyClick { extras.remove(x) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = Muted2, modifier = Modifier.size(18.dp))
                }
            }
        }
        IconPill(Icons.Filled.Add, "Add a detail") { extras.add(ExtraRow()) }
        RoyalField(notes, { notes = it }, "Notes", singleLine = false)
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
