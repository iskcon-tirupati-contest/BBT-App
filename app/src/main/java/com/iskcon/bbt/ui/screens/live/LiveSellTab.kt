package com.iskcon.bbt.ui.screens.live

import com.iskcon.bbt.ui.theme.Maroon
import com.iskcon.bbt.ui.theme.GoldSoft
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.scale
import androidx.compose.material.icons.filled.AddCircle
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
import androidx.compose.material3.FilledTonalIconButton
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

private enum class PayMode { None, Cash, Upi }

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
    onSubmitSale: (JSONObject) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(PayMode.None) }
    var flash by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var unknownCode by remember { mutableStateOf<String?>(null) }
    var lastChange by remember { mutableStateOf(0L) }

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
        query = ""
        unknownCode = null
    }

    fun handleCode(raw: String) {
        val code = normCode(raw)
        if (code.isEmpty()) return
        session.stallStock.firstOrNull { stockRowMatches(it, code) }?.let { addOne(it); return }
        if (!looksLikeCode(raw.trim())) { query = raw.trim(); return }
        run {
            try {
                val hit = JSONObject(request("/barcodes/$code", session.token))
                val row = session.stallStock.firstOrNull { it.optString("book_id") == hit.optString("book_id") }
                if (row != null) addOne(row)
                else { flash = false to "${hit.optString("title")} is not in this stall's stock"; query = ""; feedback.error() }
            } catch (e: ApiError) {
                if (e.status != 404) throw e
                unknownCode = code
                flash = false to "Unknown barcode $code"
                query = ""
                feedback.error()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (session.stallId.isEmpty()) {
            EmptyState("Choose your stall", "Open the Me tab and pick the stall you're working at.")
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
            PayMode.Upi -> if (session.razorpayEnabled) {
                RazorpayScreen(
                    session = session, run = run, submit = submit,
                    onDone = { mode = PayMode.None; session.cart.clear(); run { refreshAll() } },
                    onCash = { mode = PayMode.Cash },
                    onBack = { mode = PayMode.None }
                )
            } else {
                StallQrScreen(session, onBack = { mode = PayMode.None }) { qrId ->
                    lastChange = 0
                    val shift = session.openShift ?: return@StallQrScreen
                    onSubmitSale(
                        JSONObject().put("requestId", newRequestId()).put("locationId", session.stallId)
                            .put("shiftId", shift.getString("id")).put("paymentMethod", "upi").put("qrCodeId", qrId)
                            .put("lines", cartLinesJson(session))
                    )
                    mode = PayMode.None
                }
            }
            PayMode.None -> {
                ScanInput(
                    value = query,
                    onValueChange = { query = it },
                    onSubmit = { handleCode(it) },
                    label = "Scan barcode or type title",
                    onCameraError = { flash = false to it },
                    modifier = Modifier.fillMaxWidth()
                )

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
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Barcode $code isn't linked to a book", fontWeight = FontWeight.Medium)
                            Muted(if (canLink) "Search the title below and tap Link." else "Search by name to sell it. Ask the stall manager to link the barcode.")
                            TextButton(onClick = { unknownCode = null }) { Text("Dismiss") }
                        }
                    }
                }

                if (query.isNotBlank()) {
                    SearchResults(session, query, linkCode = unknownCode.takeIf { canLink }, onAdd = { addOne(it) }) { row, code ->
                        val body = JSONObject().put("requestId", newRequestId()).put("bookId", row.optString("book_id")).put("code", code)
                        run {
                            submit("/barcodes", body)
                            addOne(row)
                            flash = true to "Linked $code to ${row.optString("title")}"
                            refreshAll()
                        }
                    }
                } else {
                    CartList(session)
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
        CheckoutBar(
            books = session.cart.sumOf { it.quantity },
            totalPaise = session.cartEstimatePaise,
            ready = ready,
            upiLabel = if (session.razorpayEnabled) "UPI" else "UPI (stall QR)",
            onCash = { mode = PayMode.Cash },
            onUpi = { mode = PayMode.Upi }
        )
    }
    }

    LiveSellBridge.lastSaleResponse?.let { saleOk ->
        AlertDialog(
            onDismissRequest = { LiveSellBridge.lastSaleResponse = null },
            icon = {
                var shown by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { shown = true }
                val scale by animateFloatAsState(if (shown) 1f else 0.4f, animationSpec = spring(dampingRatio = 0.45f), label = "tick")
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Success, modifier = Modifier.size(56.dp).scale(scale))
            },
            title = { Text("Sale recorded") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text(formatRupees(saleOk.optLong("totalPaise")), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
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
                Button(onClick = { LiveSellBridge.lastSaleResponse = null; lastChange = 0 }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("New sale") }
            }
        )
    }
}

@Composable
private fun SearchResults(
    session: LiveSession,
    query: String,
    linkCode: String?,
    onAdd: (JSONObject) -> Unit,
    onLink: (JSONObject, String) -> Unit
) {
    val hits = session.stallStock.filter { row ->
        listOf("title", "language", "sku", "isbn").any { row.optString(it).contains(query.trim(), ignoreCase = true) }
    }.sortedWith(compareByDescending<JSONObject> { it.optInt("quantity") > 0 }.thenBy { it.optString("title") }).take(40)
    if (hits.isEmpty()) Muted("No matching books at this stall")
    hits.forEach { row ->
        val price = effectivePricePaise(row)
        val stock = row.optInt("quantity")
        val sellable = price > 0 && stock > 0
        val title = row.optString("title")
        Card(
            Modifier.fillMaxWidth().clickable(enabled = linkCode != null || sellable) { if (linkCode != null) onLink(row, linkCode) else onAdd(row) },
            colors = CardDefaults.cardColors(containerColor = if (sellable || linkCode != null) Color.White else MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(0.5.dp, GoldSoft)
        ) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BookTile(title, row.optString("language"), dimmed = !sellable)
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.Medium, maxLines = 2)
                    Muted(row.optString("language"))
                }
                if (price <= 0) {
                    Muted("Price not set")
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(52.dp)) {
                        Muted("Stock")
                        Text("$stock", color = if (stock > 0) Maroon else Danger, style = MaterialTheme.typography.titleMedium)
                    }
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(64.dp)) {
                        Muted("Price")
                        Text(formatRupees(price), style = MaterialTheme.typography.titleMedium)
                    }
                }
                when {
                    linkCode != null -> FilledTonalButton(onClick = { onLink(row, linkCode) }) { Text("Link") }
                    sellable -> Icon(Icons.Filled.AddCircle, contentDescription = "Add", tint = Maroon, modifier = Modifier.size(32.dp))
                }
            }
        }
    }
}

@Composable
private fun CartList(session: LiveSession) {
    if (session.cart.isEmpty()) {
        EmptyState("Ready for the next customer", "Scan a book's barcode, or type its name above.")
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Cart (${session.cart.size})", style = MaterialTheme.typography.titleMedium, color = Maroon)
        TextButton(onClick = { session.cart.clear() }) { Text("Clear") }
    }
    session.cart.toList().forEachIndexed { index, line ->
        Card(Modifier.fillMaxWidth().animateContentSize(), colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.5.dp, GoldSoft)) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BookTile(line.title, line.language, size = 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(line.title, fontWeight = FontWeight.Medium, maxLines = 2)
                    Muted("${line.language} • ${formatRupees(line.pricePaise)} each")
                    Text(formatRupees(line.pricePaise.toLong() * line.quantity), fontWeight = FontWeight.Bold)
                }
                FilledTonalIconButton(onClick = {
                    if (line.quantity <= 1) session.cart.removeAt(index) else session.cart[index] = line.copy(quantity = line.quantity - 1)
                }, modifier = Modifier.size(44.dp)) { Icon(if (line.quantity <= 1) Icons.Filled.Delete else Icons.Filled.Remove, contentDescription = "Less") }
                Text("${line.quantity}", modifier = Modifier.width(36.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                FilledTonalIconButton(enabled = line.quantity < line.stockQty, onClick = { session.cart[index] = line.copy(quantity = line.quantity + 1) },
                    modifier = Modifier.size(44.dp)) { Icon(Icons.Filled.Add, contentDescription = "More") }
            }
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
private fun StallQrScreen(session: LiveSession, onBack: () -> Unit, onConfirm: (String) -> Unit) {
    val qrs = session.qrs.filter { it.optString("location_id") == session.stallId && it.optString("purpose") == "books" }
    var chosen by remember { mutableStateOf(qrs.singleOrNull()?.optString("id").orEmpty()) }
    Text("UPI with stall QR", style = MaterialTheme.typography.titleLarge)
    Text(formatRupees(session.cartEstimatePaise), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Medium)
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
    onDone: () -> Unit,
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
            order = submit(
                "/payments/razorpay/start",
                JSONObject().put("requestId", newRequestId()).put("locationId", session.stallId)
                    .put("shiftId", shift.getString("id")).put("lines", cartLinesJson(session))
            )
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
    Text(formatRupees(order?.optLong("amountPaise")?.takeIf { it > 0 } ?: session.cartEstimatePaise), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Medium)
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
        "paid", "needs_review" -> Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Done: new sale") }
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

/** Fixed bar under the cart: count, total and the two payment buttons. */
@Composable
private fun CheckoutBar(books: Int, totalPaise: Long, ready: Boolean, upiLabel: String, onCash: () -> Unit, onUpi: () -> Unit) {
    Surface(tonalElevation = 6.dp, shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("$books ${if (books == 1) "book" else "books"}", style = MaterialTheme.typography.titleMedium)
                Text(formatRupees(totalPaise), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(enabled = ready, onClick = onCash, modifier = Modifier.weight(1f).height(56.dp)) {
                    Icon(Icons.Filled.Payments, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Cash", style = MaterialTheme.typography.titleMedium)
                }
                Button(enabled = ready, onClick = onUpi, modifier = Modifier.weight(1f).height(56.dp)) {
                    Icon(Icons.Filled.QrCode2, contentDescription = null); Spacer(Modifier.width(8.dp)); Text(upiLabel, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
