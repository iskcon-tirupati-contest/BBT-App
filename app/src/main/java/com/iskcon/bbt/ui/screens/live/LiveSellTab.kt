package com.iskcon.bbt.ui.screens.live

import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Ink
import androidx.compose.ui.draw.clip
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.GoldSoft
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.scale
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import com.iskcon.bbt.ui.theme.Gold
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.time.Duration
import java.time.Instant

private enum class PayMode { None, Cash, Upi, Mixed }

/** Upper-case letters and digits only, the same rule the server uses for barcodes. */
private fun normCode(s: String) = s.uppercase().filter { it.isLetterOrDigit() }

/** Looks like something a scanner produced (digits, no spaces), not a title being typed. */
private fun looksLikeCode(s: String) = s.length >= 6 && !s.contains(' ') && s.count { it.isDigit() } >= s.length / 2

private fun stockRowMatches(row: JSONObject, code: String): Boolean {
    val codes = row.optJSONArray("barcodes") ?: JSONArray()
    if ((0 until codes.length()).any { codes.optString(it) == code }) return true
    val isbn = normCode(row.optString("isbn").takeIf { it != "null" }.orEmpty())
    return isbn.isNotEmpty() && isbn == code
}

private fun cartLinesJson(session: LiveSession) = JSONArray().also { arr ->
    session.cart.forEach { arr.put(JSONObject().put("bookId", it.bookId).put("quantity", it.quantity)) }
}

/**
 * Seller POS. One field takes both a hardware scanner (keyboard input ending with Enter) and typed search;
 * the camera button uses the Google code scanner. Payment is cash with a change calculator, or UPI through a
 * Razorpay single-use QR that the server confirms (fallback: the stall's fixed QR when Razorpay is off).
 */
@Composable
fun SellTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onSubmitSale: (JSONObject) -> Unit,
    onOpenScanner: () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(PayMode.None) }
    /** Cash part of a mixed payment (0 = not mixed); the rest is paid by UPI. */
    var mixedCash by remember { mutableStateOf(0L) }
    var receiptFor by remember { mutableStateOf<String?>(null) }
    var flash by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var unknownCode by remember { mutableStateOf<String?>(null) }
    var lastChange by remember { mutableStateOf(0L) }
    var lang by remember { mutableStateOf("All") }

    val reason = session.shiftUnavailableReason
    val canLink = session.role == "stall_manager" || session.isSuperAdmin
    val feedback = rememberScanFeedback()

    fun addOne(row: JSONObject) {
        val bookId = row.optString("book_id")
        val price = effectivePricePaise(row)
        val stock = row.optInt("quantity")
        val title = row.optString("title")
        val idx = session.cart.indexOfFirst { it.bookId == bookId }
        val inCart = if (idx >= 0) session.cart[idx].quantity else 0
        flash = when {
            price <= 0 -> false to "No price set: $title"
            inCart + 1 > stock -> false to "Only $stock in stock: $title"
            else -> {
                if (idx >= 0) session.cart[idx] = session.cart[idx].copy(quantity = inCart + 1)
                else session.cart.add(CartLine(bookId, title, row.optString("language"), price, stock, 1))
                true to "Added: $title (${row.optString("language")})"
            }
        }
        if (flash?.first == true) feedback.success() else feedback.error()
        flash?.let { LiveSellBridge.scanResult = ScanResult(it.first, it.second, row) }
        query = ""
        unknownCode = null
    }

    fun handleCode(raw: String) {
        val code = normCode(raw)
        if (code.isEmpty()) return
        if (session.stallId.isEmpty()) { LiveSellBridge.scanResult = ScanResult(false, "Choose your stall on Home first", null); return }
        session.stallStock.firstOrNull { stockRowMatches(it, code) }?.let { addOne(it); return }
        if (!looksLikeCode(raw.trim())) { query = raw.trim(); return }
        run {
            try {
                val hit = JSONObject(request("/barcodes/$code", session.token))
                val row = session.stallStock.firstOrNull { it.optString("book_id") == hit.optString("book_id") }
                if (row != null) addOne(row)
                else {
                    flash = false to "${hit.optString("title")} is not in this stall's stock"; query = ""; feedback.error()
                    LiveSellBridge.scanResult = ScanResult(false, "Not in this stall's stock", null)
                }
            } catch (e: ApiError) {
                if (e.status != 404) throw e
                unknownCode = code
                flash = false to "Unknown barcode $code"
                query = ""
                feedback.error()
                LiveSellBridge.scanResult = ScanResult(false, "Unknown barcode $code", null)
            }
        }
    }

    LaunchedEffect(LiveSellBridge.scanQueue.size) {
        while (LiveSellBridge.scanQueue.isNotEmpty()) handleCode(LiveSellBridge.scanQueue.removeAt(0))
    }

    Column(Modifier.fillMaxSize()) {
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (session.stallId.isEmpty()) {
            EmptyState("Choose your stall", "Open Home and pick the stall you're working at.")
            return@Column
        }
        if (reason != null) StatusChip("Can't sell: $reason", Tone.Bad)

        when (mode) {
            PayMode.Cash -> CashScreen(
                session = session,
                onBack = { mode = PayMode.None },
                onConfirm = { received ->
                    lastChange = received - session.cartEstimatePaise
                    val shift = session.openShift ?: return@CashScreen
                    onSubmitSale(
                        JSONObject().put("requestId", newRequestId()).put("locationId", session.stallId)
                            .put("shiftId", shift.getString("id")).put("paymentMethod", "cash").put("lines", cartLinesJson(session))
                    )
                    mode = PayMode.None
                }
            )
            PayMode.Mixed -> MixedScreen(
                session = session,
                onBack = { mixedCash = 0; mode = PayMode.None },
                onNext = { cash -> mixedCash = cash; mode = PayMode.Upi }
            )
            // Razorpay needs the network; offline (or Razorpay off) the UPI part goes to the stall's fixed QR.
            PayMode.Upi -> if (session.razorpayEnabled && !session.offline) {
                RazorpayScreen(
                    session = session, run = run, submit = submit, cashPaise = mixedCash,
                    onDone = { saleId ->
                        mode = PayMode.None; mixedCash = 0; session.cart.clear(); run { refreshAll() }
                        if (saleId != null) receiptFor = saleId
                    },
                    onCash = { mixedCash = 0; mode = PayMode.Cash },
                    onBack = { mixedCash = 0; mode = PayMode.None }
                )
            } else {
                StallQrScreen(session, cashPaise = mixedCash, onBack = { mixedCash = 0; mode = PayMode.None }) { qrId ->
                    lastChange = 0
                    val shift = session.openShift ?: return@StallQrScreen
                    val body = JSONObject().put("requestId", newRequestId()).put("locationId", session.stallId)
                        .put("shiftId", shift.getString("id")).put("qrCodeId", qrId).put("lines", cartLinesJson(session))
                    if (mixedCash > 0) body.put("paymentMethod", "mixed").put("cashPaise", mixedCash) else body.put("paymentMethod", "upi")
                    onSubmitSale(body)
                    mixedCash = 0
                    mode = PayMode.None
                }
            }
            PayMode.None -> {
                ScanInput(
                    value = query,
                    onValueChange = { query = it },
                    onSubmit = { handleCode(it) },
                    label = "Search by title, SKU or code",
                    onCameraError = { flash = false to it },
                    modifier = Modifier.fillMaxWidth(),
                    onCamera = onOpenScanner
                )

                val languages = remember(session.stallStock) {
                    session.stallStock.map { it.optString("language") }.filter { it.isNotBlank() && it != "null" }
                        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
                }
                if (languages.size > 1) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (listOf("All") + languages).forEach { l -> RoyalChip(l, lang == l) { lang = l } }
                    }
                }

                LaunchedEffect(flash) { if (flash != null) { delay(2500); flash = null } }
                val lastFlash = remember { mutableStateOf(true to "") }
                flash?.let { lastFlash.value = it }
                AnimatedVisibility(visible = flash != null, enter = fadeIn(), exit = fadeOut()) {
                    val (good, text) = lastFlash.value
                    Surface(color = (if (good) Success else Danger).copy(alpha = 0.12f), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(if (good) Icons.Filled.CheckCircle else Icons.Filled.Error, contentDescription = null, tint = if (good) Success else Danger)
                            Text(text, color = if (good) Success else Danger, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                unknownCode?.let { code ->
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.8.dp, Danger.copy(alpha = 0.4f))) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Barcode $code isn't linked to a book", fontWeight = FontWeight.Medium)
                            Muted(if (canLink) "Search the title above and tap Link." else "Search by name to sell it. Ask the stall manager to link the barcode.")
                            TextButton(onClick = { unknownCode = null }) { Text("Dismiss") }
                        }
                    }
                }

                BookList(
                    session, query, lang, linkCode = unknownCode.takeIf { canLink },
                    onAdd = { addOne(it) },
                    onLess = { bookId ->
                        val i = session.cart.indexOfFirst { it.bookId == bookId }
                        if (i >= 0) { val l = session.cart[i]; if (l.quantity <= 1) session.cart.removeAt(i) else session.cart[i] = l.copy(quantity = l.quantity - 1) }
                    }
                ) { row, code ->
                    val body = JSONObject().put("requestId", newRequestId()).put("bookId", row.optString("book_id")).put("code", code)
                    run {
                        submit("/barcodes", body)
                        addOne(row)
                        flash = true to "Linked $code to ${row.optString("title")}"
                        refreshAll()
                    }
                }
            }
        }
    }
    AnimatedVisibility(
        visible = mode == PayMode.None && session.cart.isNotEmpty() && session.stallId.isNotEmpty(),
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut()
    ) {
        val ready = session.canRecordSale && !session.busy && session.cart.all { it.quantity in 1..it.stockQty && it.pricePaise > 0 }
        SalePanel(session, ready, onPay = { m -> mixedCash = 0; mode = m })
    }
    }

    receiptFor?.let { id -> ReceiptDialog(session, id, onDismiss = { receiptFor = null }) }

    LiveSellBridge.lastSaleResponse?.let { saleOk ->
        val offline = saleOk.optBoolean("offline")
        AlertDialog(
            onDismissRequest = { LiveSellBridge.lastSaleResponse = null },
            icon = {
                var shown by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { shown = true }
                val scale by animateFloatAsState(if (shown) 1f else 0.4f, animationSpec = spring(dampingRatio = 0.45f), label = "tick")
                Icon(if (offline) Icons.Filled.CloudDone else Icons.Filled.CheckCircle, contentDescription = null, tint = if (offline) Gold else Success, modifier = Modifier.size(56.dp).scale(scale))
            },
            title = { Text(if (offline) "Saved on this phone" else "Sale recorded") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text(formatRupees(saleOk.optLong("totalPaise")), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                    if (offline) Muted("No network. It syncs automatically when the network is back. Receipt will be available after sync.")
                    else if (saleOk.optLong("receiptNo") > 0) Muted("Receipt BBT-%06d".format(saleOk.optLong("receiptNo")))
                    if (lastChange > 0) {
                        Spacer(Modifier.height(12.dp))
                        Surface(color = Gold.copy(alpha = 0.22f), shape = MaterialTheme.shapes.medium) {
                            Column(Modifier.padding(horizontal = 24.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Give change", style = MaterialTheme.typography.labelLarge)
                                Text(formatRupees(lastChange), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { LiveSellBridge.lastSaleResponse = null; lastChange = 0 }, modifier = Modifier.height(52.dp)) { Text("New sale") }
            },
            dismissButton = {
                if (!offline) OutlinedButton(onClick = {
                    receiptFor = saleOk.optString("id"); LiveSellBridge.lastSaleResponse = null; lastChange = 0
                }, modifier = Modifier.height(52.dp)) { Text("Receipt") }
            }
        )
    }
}

/** Split payment: part in cash, the rest by UPI (Razorpay QR, or the stall QR when Razorpay is off / offline). */
@Composable
private fun MixedScreen(session: LiveSession, onBack: () -> Unit, onNext: (Long) -> Unit) {
    val due = session.cartEstimatePaise
    var cashText by remember { mutableStateOf("") }
    val cash = (cashText.toLongOrNull() ?: 0L) * 100
    val upi = due - cash
    Text("Mixed payment", style = MaterialTheme.typography.titleLarge, color = Navy)
    Muted("Total due")
    Text(formatRupees(due), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Medium)
    OutlinedTextField(
        cashText, { v -> cashText = v.filter { it.isDigit() }.take(7) },
        label = { Text("Cash part (₹)") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
    )
    if (cashText.isNotEmpty()) {
        if (cash in 1 until due) Text("UPI part ${formatRupees(upi)}", style = MaterialTheme.typography.headlineSmall, color = Navy)
        else Text("Cash part must be more than ₹0 and less than ${formatRupees(due)}", color = Danger)
    }
    SaffronButton("Next: UPI ${if (cash in 1 until due) formatRupees(upi) else ""}", enabled = cash in 1 until due && session.canRecordSale && !session.busy,
        onClick = { onNext(cash) }, icon = Icons.Filled.QrCode2)
    TextButton(onClick = onBack) { Text("Back to cart") }
}

/** Stall books as cover rows with − qty + steppers. Filtered by language chip and the search text. */
@Composable
private fun BookList(
    session: LiveSession,
    query: String,
    lang: String,
    linkCode: String?,
    onAdd: (JSONObject) -> Unit,
    onLess: (String) -> Unit,
    onLink: (JSONObject, String) -> Unit
) {
    val q = query.trim()
    val all = session.stallStock.filter { row ->
        (lang == "All" || row.optString("language") == lang) &&
            (q.isEmpty() || listOf("title", "language", "sku", "isbn").any { row.optString(it).contains(q, ignoreCase = true) })
    }
    val hits = all.sortedWith(compareByDescending<JSONObject> { it.optInt("quantity") > 0 }.thenBy { it.optString("title") }).take(60)
    if (hits.isEmpty()) { Muted(if (q.isEmpty()) "No books at this stall yet" else "No matching books at this stall"); return }
    hits.forEach { row ->
        val bookId = row.optString("book_id")
        val price = effectivePricePaise(row)
        val stock = row.optInt("quantity")
        val sellable = price > 0 && stock > 0
        val inCart = session.cart.firstOrNull { it.bookId == bookId }?.quantity ?: 0
        val title = row.optString("title")
        Card(
            Modifier.fillMaxWidth().animateContentSize(),
            colors = CardDefaults.cardColors(containerColor = if (sellable || linkCode != null) Color.White else Color(0xFFF6F1E8)),
            border = BorderStroke(if (inCart > 0) 1.5.dp else 0.5.dp, if (inCart > 0) Saffron else GoldSoft),
            elevation = CardDefaults.cardElevation(defaultElevation = if (inCart > 0) 3.dp else 1.dp)
        ) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BookTile(title, row.optString("language"), size = 68.dp, dimmed = !sellable)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = Navy, maxLines = 2)
                    LanguagePill(row.optString("language"))
                    if (price > 0) Text(formatRupees(price), style = MaterialTheme.typography.titleLarge, color = Navy)
                    else Text("Price not set", color = Danger, style = MaterialTheme.typography.bodyMedium)
                    Text("Stock: $stock", color = if (stock > 0) Success else Danger, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
                if (linkCode != null) {
                    FilledTonalButton(onClick = { onLink(row, linkCode) }) { Text("Link") }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StepButton(Icons.Filled.Remove, "Less", filled = false, enabled = inCart > 0) { onLess(bookId) }
                        Text("$inCart", style = MaterialTheme.typography.titleLarge, color = Navy, textAlign = TextAlign.Center, modifier = Modifier.width(28.dp))
                        StepButton(Icons.Filled.Add, "Add", filled = true, enabled = sellable && inCart < stock) { onAdd(row) }
                    }
                }
            }
        }
    }
    if (all.size > hits.size) Muted("Showing ${hits.size} of ${all.size}. Type a name to find others.")
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = if (filled) (if (enabled) SaffronDeep else Color(0xFFE6D9C6)) else Color.White,
        border = if (filled) null else BorderStroke(1.dp, if (enabled) GoldSoft else Color(0xFFEDE4D6)),
        shadowElevation = if (filled && enabled) 2.dp else 0.dp,
        modifier = Modifier.size(38.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = if (filled) Color.White else if (enabled) Navy else Color(0xFFBDB2A2))
        }
    }
}

@Composable
private fun CashScreen(session: LiveSession, onBack: () -> Unit, onConfirm: (Long) -> Unit) {
    val due = session.cartEstimatePaise
    var receivedText by remember { mutableStateOf("") }
    val received = (receivedText.toLongOrNull() ?: 0L) * 100
    val change = received - due
    val dueRupees = (due + 99) / 100
    val quick = listOf(dueRupees, ((dueRupees + 99) / 100) * 100, ((dueRupees + 499) / 500) * 500, 2000L).distinct().filter { it >= dueRupees }

    Text("Cash payment", style = MaterialTheme.typography.titleLarge)
    Muted("Amount due")
    Text(formatRupees(due), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Medium)
    OutlinedTextField(
        receivedText, { v -> receivedText = v.filter { it.isDigit() }.take(7) },
        label = { Text("Cash received (₹)") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        quick.forEach { r -> OutlinedButton(onClick = { receivedText = r.toString() }) { Text(if (r == dueRupees) "Exact" else "₹$r") } }
    }
    if (receivedText.isNotEmpty()) {
        if (change >= 0) Text("Give change ${formatRupees(change)}", style = MaterialTheme.typography.headlineSmall, color = Success)
        else Text("Short by ${formatRupees(-change)}", style = MaterialTheme.typography.titleMedium, color = Danger)
    }
    Button(enabled = received >= due && !session.busy && session.canRecordSale, onClick = { onConfirm(received) }, modifier = Modifier.fillMaxWidth()) {
        Text("Confirm cash sale")
    }
    TextButton(onClick = onBack) { Text("Back to cart") }
}

@Composable
private fun StallQrScreen(session: LiveSession, cashPaise: Long, onBack: () -> Unit, onConfirm: (String) -> Unit) {
    val qrs = session.qrs.filter { it.optString("location_id") == session.stallId && it.optString("purpose") == "books" }
    var chosen by remember { mutableStateOf(qrs.singleOrNull()?.optString("id").orEmpty()) }
    Text("UPI with stall QR", style = MaterialTheme.typography.titleLarge)
    Text(formatRupees(session.cartEstimatePaise - cashPaise), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Medium)
    if (cashPaise > 0) Muted("Mixed: take ${formatRupees(cashPaise)} in cash too (total ${formatRupees(session.cartEstimatePaise)})")
    Muted("Check the payment on the stall's UPI app before confirming.")
    if (qrs.isEmpty()) Text("No QR configured for this stall", color = Danger)
    qrs.forEach { q ->
        OutlinedButton(onClick = { chosen = q.optString("id") }) { Text((if (chosen == q.optString("id")) "✓ " else "") + q.optString("qr_identifier")) }
    }
    Button(enabled = chosen.isNotEmpty() && !session.busy && session.canRecordSale, onClick = { onConfirm(chosen) }, modifier = Modifier.fillMaxWidth()) {
        Text("Payment received: confirm")
    }
    TextButton(onClick = onBack) { Text("Back to cart") }
}

@Composable
private fun RazorpayScreen(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    cashPaise: Long,
    onDone: (saleId: String?) -> Unit,
    onCash: () -> Unit,
    onBack: () -> Unit
) {
    var order by remember { mutableStateOf<JSONObject?>(null) }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    var secondsLeft by remember { mutableStateOf(0L) }
    val status = order?.optString("status").orEmpty()

    fun startOrder() {
        val shift = session.openShift ?: return
        run {
            val body = JSONObject().put("requestId", newRequestId()).put("locationId", session.stallId)
                .put("shiftId", shift.getString("id")).put("lines", cartLinesJson(session))
            if (cashPaise > 0) body.put("cashPaise", cashPaise)
            order = submit("/payments/razorpay/start", body)
        }
    }
    LaunchedEffect(Unit) { startOrder() }
    val url = order?.optString("qrImageUrl").orEmpty()
    LaunchedEffect(url) {
        if (url.isBlank() || url == "null") return@LaunchedEffect
        qr = withContext(Dispatchers.IO) { runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull() }
    }
    val orderId = order?.optString("orderId").orEmpty()
    LaunchedEffect(orderId) {
        if (orderId.isBlank()) return@LaunchedEffect
        val expires = runCatching { Instant.parse(order?.optString("expiresAt")) }.getOrNull()
        var tick = 0
        while (order?.optString("status") == "pending") {
            secondsLeft = expires?.let { maxOf(0, Duration.between(Instant.now(), it).seconds) } ?: 0
            if (tick % 3 == 0) runCatching { order = JSONObject(request("/payments/razorpay/orders/$orderId", session.token)) }
            tick++
            delay(1000)
        }
    }
    fun cancel(then: () -> Unit) {
        if (orderId.isBlank()) { then(); return }
        run {
            val r = JSONObject(request("/payments/razorpay/cancel", session.token, JSONObject().put("orderId", orderId)))
            order = r
            if (r.optString("status") != "paid") then()
        }
    }

    Text("UPI payment", style = MaterialTheme.typography.titleLarge)
    Text(formatRupees(order?.optLong("amountPaise")?.takeIf { it > 0 } ?: (session.cartEstimatePaise - cashPaise)), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Medium)
    if (cashPaise > 0) Muted("Mixed: take ${formatRupees(cashPaise)} in cash too. Cash is recorded when the UPI is paid.")
    when (status) {
        "" -> if (session.busy) Muted("Creating QR…") else {
            Muted("Couldn't create the QR. Try again, or take cash.")
            Button(enabled = session.pending.isEmpty(), onClick = { startOrder() }) { Text("Try again") }
        }
        "pending" -> {
            qr?.let { Image(it.asImageBitmap(), contentDescription = "UPI QR code", modifier = Modifier.size(240.dp)) }
                ?: Muted("Loading QR…")
            Text("Customer scans with any UPI app")
            Text("Waiting for payment… ${secondsLeft / 60}:${"%02d".format(secondsLeft % 60)}", color = MaterialTheme.colorScheme.primary)
        }
        "paid" -> Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Success.copy(alpha = 0.12f))) {
            Column(Modifier.padding(12.dp)) {
                Text("Paid ${formatRupees(order!!.optLong("amountPaise"))}", style = MaterialTheme.typography.titleLarge, color = Success)
                Muted("Confirmed by Razorpay • ${order!!.optString("paymentId")}")
            }
        }
        "needs_review" -> Column {
            Text("Payment received but the sale couldn't be recorded.", color = Danger, fontWeight = FontWeight.Medium)
            Muted(order!!.optString("reviewReason") + ". Admin will resolve it. Don't take the money again.")
        }
        "expired" -> Text("QR expired without payment. Go back and try again.", color = Danger)
        "cancelled" -> Muted("Payment cancelled.")
    }
    when (status) {
        "paid" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onDone(order?.optString("saleId")?.takeIf { it.isNotBlank() && it != "null" }) }, modifier = Modifier.weight(1f)) { Text("Receipt") }
            Button(onClick = { onDone(null) }, modifier = Modifier.weight(1f)) { Text("New sale") }
        }
        "needs_review" -> Button(onClick = { onDone(null) }, modifier = Modifier.fillMaxWidth()) { Text("Done: new sale") }
        "pending" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !session.busy, onClick = { cancel(onCash) }, modifier = Modifier.weight(1f)) { Text("Switch to cash") }
            TextButton(enabled = !session.busy, onClick = { cancel(onBack) }, modifier = Modifier.weight(1f)) { Text("Cancel") }
        }
        else -> TextButton(onClick = onBack) { Text("Back to cart") }
    }
}

@Composable
private fun EmptyState(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Muted(body)
    }
}

/** "Current Sale" panel under the list: fold-out lines, total, UPI/Cash choice and the big Complete Sale button. */
@Composable
private fun SalePanel(session: LiveSession, ready: Boolean, onPay: (PayMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var pay by remember { mutableStateOf(PayMode.Upi) }
    val books = session.cart.sumOf { it.quantity }
    val total = session.cartEstimatePaise
    Surface(
        color = Color.White, shadowElevation = 14.dp,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        border = BorderStroke(0.8.dp, GoldSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.ShoppingCart, contentDescription = null, tint = SaffronDeep)
                Text("  Current Sale", style = MaterialTheme.typography.titleMedium, color = Navy, modifier = Modifier.weight(1f))
                Text("$books ${if (books == 1) "book" else "books"}", color = Navy)
                Icon(if (open) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp, contentDescription = if (open) "Hide lines" else "Show lines", tint = Navy)
            }
            if (open) {
                Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    session.cart.toList().forEachIndexed { index, line ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${line.title} × ${line.quantity}", modifier = Modifier.weight(1f), maxLines = 1, color = Ink)
                            Text(formatRupees(line.pricePaise.toLong() * line.quantity), color = Ink)
                            IconButton(onClick = {
                                if (line.quantity <= 1) session.cart.removeAt(index) else session.cart[index] = line.copy(quantity = line.quantity - 1)
                            }, modifier = Modifier.size(32.dp)) {
                                Icon(if (line.quantity <= 1) Icons.Filled.Delete else Icons.Filled.Remove, contentDescription = "Less", tint = Danger, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    TextButton(onClick = { session.cart.clear() }) { Text("Clear sale", color = Danger) }
                }
            }
            HorizontalDivider(color = GoldSoft)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Total Payable", style = MaterialTheme.typography.titleMedium, color = Navy, modifier = Modifier.weight(1f))
                Text(formatRupees(total), style = MaterialTheme.typography.headlineMedium, color = Navy, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, GoldSoft, RoundedCornerShape(12.dp))) {
                PayOption(Icons.Filled.QrCode2, if (session.razorpayEnabled && !session.offline) "UPI" else "UPI (QR)", pay == PayMode.Upi, Modifier.weight(1f)) { pay = PayMode.Upi }
                PayOption(Icons.Filled.Payments, "Cash", pay == PayMode.Cash, Modifier.weight(1f)) { pay = PayMode.Cash }
                PayOption(Icons.AutoMirrored.Filled.CallSplit, "Mixed", pay == PayMode.Mixed, Modifier.weight(1f)) { pay = PayMode.Mixed }
            }
            SaffronButton("Complete Sale (${formatRupees(total)})", enabled = ready, onClick = { onPay(pay) })
        }
    }
}

@Composable
private fun PayOption(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(46.dp).background(if (selected) Navy else Color.White).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) Gold else Navy)
        Text("  $label", color = if (selected) Color.White else Navy, style = MaterialTheme.typography.titleMedium)
    }
}
