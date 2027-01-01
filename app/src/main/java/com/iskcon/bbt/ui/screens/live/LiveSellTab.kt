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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant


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
    session.cart.forEach { arr.put(JSONObject().put("bookId", it.bookId).put("quantity", it.quantity).put("priceChoice", if (it.useMax && it.hasRange) "max" else "min")) }
}

/** Adds the cart's discount, free offers and the customer's name and mobile (if any) to a sale or Razorpay body. */
private fun JSONObject.withCartExtras(session: LiveSession): JSONObject {
    if (session.offers.isNotEmpty()) put("offers", JSONArray().also { arr ->
        session.offers.forEach { arr.put(JSONObject().put("bookId", it.bookId).put("quantity", it.quantity)) }
    })
    session.customerName.trim().takeIf { it.isNotEmpty() }?.let { put("customerName", it) }
    session.customerPhone.takeIf { it.isNotEmpty() && session.customerPhoneOk }?.let { put("customerPhone", it) }
    val d = session.cartDiscountPaise
    if (d > 0) {
        put("discountPaise", d)
        session.discountReason.trim().takeIf { it.isNotEmpty() }?.let { put("discountReason", it) }
    }
    return this
}

/**
 * Quick Sell. Tap the books, then Cash, Online or Offline. A cash or stall-QR sale is saved on the phone at once
 * ([onHold]) and sent in the background, so the next customer never waits; Undo takes it back for a few seconds.
 * The find field also takes a hardware scanner (keyboard input ending with Enter).
 */
@Composable
fun SellTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    /** Saves a sale on the phone; throws when it cannot. */
    onHold: (JSONObject) -> Unit,
    onUndo: (String) -> Boolean,
    /** Sends the saved sales now. */
    onSend: suspend () -> Unit,
    /** A sale was recorded by the server: fetch stock and totals again, without making anyone wait. */
    onSold: () -> Unit,
    onSelectStall: (String) -> Unit,
    /** Everything from the server again, for a shift that has changed. */
    onRefresh: suspend () -> Unit,
    onOpenScanner: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(TOP_TAB) }
    var lastBook by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(PayMode.None) }
    /** Cash part of a mixed payment (0 = not mixed); the rest is paid by UPI. */
    var mixedCash by remember { mutableStateOf(0L) }
    var receiptFor by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var unknownCode by remember { mutableStateOf<String?>(null) }
    /** Title and barcode linked a moment ago, so a wrong tap can be undone. */
    var lastLink by remember { mutableStateOf<Pair<String, String>?>(null) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val focus = LocalFocusManager.current

    val reason = session.shiftUnavailableReason
    val shift = rememberSellShift(session)
    ShiftWatch(session, selling = reason == null, refreshAll = onRefresh)
    rememberStallQr(session, session.stallId) // on the phone before it is needed, also for when the network drops
    val canLink = session.role == "stall_manager" || session.isSuperAdmin
    val feedback = rememberScanFeedback()

    /** Adds one copy; returns why it can't be added, or null. */
    fun add(row: JSONObject): String? {
        val bookId = row.optString("book_id")
        val title = row.optString("title")
        val stock = row.optInt("quantity")
        val max = maxPricePaise(row)
        val i = session.cart.indexOfFirst { it.bookId == bookId }
        val inCart = if (i >= 0) session.cart[i].quantity else 0
        if (effectivePricePaise(row) <= 0) return "No price set: $title"
        if (inCart + session.offerQty(bookId) + 1 > stock) return if (stock <= 0) "None left here: $title" else "Only $stock here: $title"
        if (i >= 0) session.cart[i] = session.cart[i].copy(quantity = inCart + 1)
        else session.cart.add(CartLine(bookId, title, row.optString("language"), effectivePricePaise(row), max, stock, 1, useMax = max > 0))
        lastBook = bookId
        return null
    }

    fun tapped(row: JSONObject) {
        problem = add(row)
        haptics.performHapticFeedback(if (problem == null) HapticFeedbackType.TextHandleMove else HapticFeedbackType.LongPress)
        if (query.isNotEmpty() && problem == null) { query = ""; focus.clearFocus() }
    }

    /** A scanned book: beep, and the result on the scan screen. */
    fun scanned(row: JSONObject) {
        val why = if (LiveSellBridge.scanForOffer) session.addOffer(row) else add(row)
        if (why == null) feedback.success() else feedback.error()
        problem = why
        LiveSellBridge.scanResult = ScanResult(why == null, why ?: if (LiveSellBridge.scanForOffer) "Free item added" else "Added: ${row.optString("title")}", row)
        query = ""
        unknownCode = null
    }

    fun refuse(why: String) {
        problem = why
        LiveSellBridge.scanResult = ScanResult(false, why, null)
        feedback.error()
    }

    fun handleCode(raw: String) {
        val code = normCode(raw)
        if (code.isEmpty() || unknownCode != null) return // still asking which book the last one was
        session.shiftUnavailableReason?.let { refuse(it); return }
        session.stallStock.firstOrNull { stockRowMatches(it, code) }?.let { scanned(it); return }
        if (!looksLikeCode(raw.trim())) { query = raw.trim(); return }
        // Do not use run() here: its busy-gate silently drops scans while stock is refreshing.
        scope.launch {
            try {
                val path = "/barcodes/" + URLEncoder.encode(code, Charsets.UTF_8.name())
                val hit = JSONObject(request(path, session.token))
                val row = session.stallStock.firstOrNull { it.optString("book_id") == hit.optString("book_id") }
                if (row != null) scanned(row)
                else { query = ""; refuse("${hit.optString("title")} (${hit.optString("language")}) is not in this stall's stock") }
            } catch (e: ApiError) {
                if (e.status != 404) { refuse(e.message ?: "Lookup failed"); return@launch }
                unknownCode = code
                query = ""
                refuse("New barcode $code")
            } catch (e: Exception) {
                refuse(e.message ?: "Lookup failed")
            }
        }
    }

    fun clearScreen() { mode = PayMode.None; mixedCash = 0; LiveSellBridge.showCart = false; query = ""; tab = TOP_TAB; lastBook = ""; problem = null }

    /** What stops this sale, or null when it can be saved. */
    fun notReady(): String? = when {
        session.cart.isEmpty() -> "No books in this sale"
        session.shiftUnavailableReason != null -> session.shiftUnavailableReason
        session.pending.isNotEmpty() -> "Finish the request shown at the top first"
        !session.customerPhoneOk -> "The customer's mobile needs 10 digits"
        session.cart.any { it.quantity + session.offerQty(it.bookId) > it.stockQty } -> "More books than this stall has"
        session.offerUsedPaise > session.offerPoolPaise -> "The free gifts are more than this sale allows"
        else -> null
    }

    /** Cash, or money seen on the stall's own QR: saved on the phone, and the next sale can start. */
    fun save(qrId: String?) {
        if (session.cart.isEmpty()) return // a second tap on the same button
        notReady()?.let { problem = it; return }
        val shift = session.openShift ?: return
        val total = session.cartEstimatePaise
        val cash = if (qrId == null) total else mixedCash
        val id = newRequestId()
        val body = JSONObject().put("requestId", id).put("locationId", session.stallId).put("shiftId", shift.getString("id")).put("lines", cartLinesJson(session)).withCartExtras(session)
        when {
            qrId == null -> body.put("paymentMethod", "cash")
            mixedCash > 0 -> body.put("paymentMethod", "mixed").put("cashPaise", mixedCash).put("qrCodeId", qrId)
            else -> body.put("paymentMethod", "upi").put("qrCodeId", qrId)
        }
        try { onHold(body) } catch (e: IllegalStateException) { problem = e.message; return }
        session.saved = SavedSale(id, total, cash, if (qrId == null) "cash saved" else if (mixedCash > 0) "saved, ${formatRupees(mixedCash)} of it cash" else "offline payment saved", CartSnapshot(session))
        session.clearCart()
        clearScreen()
    }

    fun pay(m: PayMode) {
        val online = session.razorpayEnabled && !session.offline
        problem = notReady() ?: when {
            m == PayMode.Upi && !session.razorpayEnabled -> "Online payment is switched off now. Use Cash or Offline."
            m == PayMode.Upi && !online -> "No network: use Cash or Offline."
            m == PayMode.Offline && stallQr(session, session.stallId) == null -> "This stall has no QR picture yet. The admin adds it under Stalls."
            else -> null
        }
        if (problem != null) return
        session.message = ""
        mixedCash = 0
        LiveSellBridge.showCart = false
        if (m == PayMode.Cash) save(null) else mode = m
    }

    LaunchedEffect(LiveSellBridge.scanQueue.size) {
        while (LiveSellBridge.scanQueue.isNotEmpty()) handleCode(LiveSellBridge.scanQueue.removeAt(0))
    }
    LaunchedEffect(session.offerPoolPaise, session.offerUsedPaise) { session.trimOffers() }
    LaunchedEffect(mode) { LiveSellBridge.paying = mode != PayMode.None }
    DisposableEffect(Unit) { onDispose { LiveSellBridge.paying = false } }
    LaunchedEffect(session.cart.isEmpty()) { if (session.cart.isEmpty()) LiveSellBridge.showCart = false }
    LaunchedEffect(problem) { if (problem != null) { delay(3500); problem = null } }
    LaunchedEffect(lastLink) { if (lastLink != null) { delay(60_000); lastLink = null } }
    LaunchedEffect(unknownCode) {
        BarcodeBridge.ask = unknownCode?.let { code ->
            BarcodeBridge.Ask(code, canLink, onClose = { unknownCode = null; LiveSellBridge.scanResult = null }) { row ->
                scanned(row) // closes the question
                lastLink = row.optString("title") to code
            }
        }
    }
    DisposableEffect(Unit) { onDispose { BarcodeBridge.ask = null } }
    // The strip goes by itself: with the next customer once Undo is over, or after half a minute.
    LaunchedEffect(session.saved?.cart) { if (session.saved != null) { delay(30_000); session.saved = null } }

    receiptFor?.let { id -> RoyalDialog("Sale", "Receipt", { receiptFor = null }, dismiss = "Close") { ShareReceiptButtons(session, id) } }

    // Back: search -> tab -> the sale -> out. An Online or EMI payment in progress must be cancelled with its own button.
    BackHandler(enabled = mode == PayMode.None && reason == null && session.cart.isNotEmpty()) { LiveSellBridge.showCart = true }
    BackHandler(enabled = mode == PayMode.None && reason == null && (query.isNotEmpty() || tab != TOP_TAB)) { query = ""; tab = TOP_TAB }
    BackHandler(enabled = mode != PayMode.None) { if (mode == PayMode.Mixed || mode == PayMode.Offline) { mixedCash = 0; mode = PayMode.None } }

    if (mode != PayMode.None) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (mode) {
                PayMode.Mixed -> MixedScreen(session, onBack = { mixedCash = 0; mode = PayMode.None }, onNext = { cash, rest -> mixedCash = cash; mode = rest })
                PayMode.Upi -> RazorpayScreen(
                    session = session, run = run, submit = submit, cashPaise = mixedCash,
                    onDone = { saleId, paid ->
                        if (saleId != null) session.saved = SavedSale("", paid + mixedCash, mixedCash, "paid online", CartSnapshot(session), saleId)
                        session.clearCart(); clearScreen(); onSold()
                    },
                    onCash = { mixedCash = 0; mode = PayMode.None; save(null) },
                    onStallQr = { mode = PayMode.Offline },
                    onBack = { mixedCash = 0; mode = PayMode.None }
                )
                PayMode.Offline -> OfflineQrScreen(
                    session, cashPaise = mixedCash,
                    onBack = { mixedCash = 0; mode = PayMode.None },
                    onCancelOrder = { session.clearCart(); clearScreen() }
                ) { qrId -> save(qrId) }
                PayMode.Emi -> EmiScreen(
                    session = session, run = run, submit = submit,
                    onDone = { saleId -> session.clearCart(); clearScreen(); onSold(); receiptFor = saleId },
                    onCash = { mode = PayMode.None; save(null) },
                    onUpi = { mode = PayMode.Upi },
                    onBack = { mode = PayMode.None }
                )
                else -> Unit
            }
            problem?.let { Text(it, color = Danger, fontWeight = FontWeight.SemiBold) }
        }
        return
    }

    // Out of a shift there is nothing to search, scan or sell: another page, not this one with a message on it.
    if (reason != null) {
        Box(Modifier.fillMaxSize()) {
            OutOfShift(session, shift, reason, onSelectStall) { run { onRefresh() } }
            OpenShiftSheet(session, shift)
        }
        return
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            val waiting = OfflineStore.unsent(session).count { session.offline || it.optInt("tries") > 0 }
            SellHeader(if (session.stallId.isEmpty()) "" else session.locationName(session.stallId), if (waiting > 0) "$waiting to send" else if (session.offline) "No network" else "", query, { query = it }, { handleCode(it) }, { LiveSellBridge.scanForOffer = false; onOpenScanner() }, { problem = it })
            CloseShiftLine(session, shift)
            kotlin.run {
                val rows = remember(session.stock, session.stallId) { sellRows(session) }
                val tabs = remember(rows) { sellTabs(rows) }
                if (query.isBlank()) SellTabs(tabs, tab) { tab = it }
                lastLink?.let { (title, code) ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Muted("New barcode saved for $title") }
                        TextButton(enabled = !session.busy, onClick = { run { unlinkBarcode(session, code); lastLink = null; session.message = "Barcode removed. Check the sale." } }) { Text("Wrong book? Undo") }
                    }
                }
                val saved = session.saved
                val canUndo = saved != null && OfflineStore.canUndo(session, saved.requestId)
                val strip = saved != null && (canUndo || session.cart.isEmpty())
                // The strips lie over the tiles: a book must never move away from under a finger.
                Box(Modifier.weight(1f)) {
                    SellGrid(session, rows, tabs, tab, query, if (strip) 76.dp else 0.dp) { tapped(it) }
                    Column(Modifier.align(Alignment.BottomCenter)) {
                        problem?.let { ProblemStrip(it) }
                        if (strip && saved != null) SavedStrip(
                            saved, canUndo, sent = saved.saleId != null,
                            onUndo = {
                                if (!onUndo(saved.requestId)) problem = "Too late to undo: the sale is recorded. Open it under Bills."
                                else {
                                    // The next customer's books stay; otherwise this sale comes back to be corrected.
                                    if (session.cart.isEmpty()) session.restoreCart(saved.cart) else session.message = "${formatRupees(saved.totalPaise)} sale removed"
                                    session.saved = null
                                }
                            },
                            onReceipt = {
                                scope.launch {
                                    if (session.saved?.saleId == null) onSend()
                                    val id = session.saved?.saleId
                                    if (id != null) receiptFor = id else problem = "No network. Send the receipt from Bills later."
                                }
                            }
                        )
                    }
                }
                if (session.cart.isNotEmpty()) PayBar(
                    session, lastBook, online = session.razorpayEnabled && !session.offline, offline = stallQr(session, session.stallId) != null,
                    onMore = { focus.clearFocus(); LiveSellBridge.showCart = true }, onPay = { pay(it) }
                )
            }
        }
        SaleSheet(
            session, LiveSellBridge.showCart && session.cart.isNotEmpty(),
            canMix = (session.razorpayEnabled && !session.offline) || stallQr(session, session.stallId) != null,
            canEmi = session.razorpayEnabled && !session.offline && session.emiEnabled && session.cartEstimatePaise >= session.emiMinPaise,
            onClose = { LiveSellBridge.showCart = false }, onScanGift = { LiveSellBridge.scanForOffer = true; onOpenScanner() }, onPay = { pay(it) }
        )
        val undo = session.saved?.let { OfflineStore.canUndo(session, it.requestId) } == true
        CloseShiftSheet(session, shift, quiet = session.cart.isEmpty() && query.isEmpty() && !undo && receiptFor == null && unknownCode == null)
    }
}

/** Only for people who work at more than one stall. */
@Composable
internal fun StallPicker(session: LiveSession, onSelect: (String) -> Unit) {
    if (session.stallLocations.isEmpty()) Muted("No stall is given to you yet. Ask the admin.")
    else if (session.stallLocations.size > 1 || session.stallId.isEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        session.stallLocations.forEach { loc -> loc.optString("id").let { id -> RoyalChip(loc.optString("name"), session.stallId == id) { onSelect(id) } } }
    }
}

/** Split payment: part in cash, the rest Online (Razorpay) or Offline (the stall's own QR). */
@Composable
private fun MixedScreen(session: LiveSession, onBack: () -> Unit, onNext: (Long, PayMode) -> Unit) {
    val due = session.cartEstimatePaise
    var cashText by remember { mutableStateOf("") }
    val cash = (cashText.toLongOrNull() ?: 0L) * 100
    val upi = due - cash
    val online = session.razorpayEnabled && !session.offline
    val offlineQr = stallQr(session, session.stallId) != null
    var offline by remember { mutableStateOf(!online) }
    val rest = if ((offline || !online) && offlineQr) PayMode.Offline else PayMode.Upi
    Text("Mixed payment", style = MaterialTheme.typography.titleLarge, color = Navy)
    Muted("Total due")
    Text(formatRupees(due), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Medium)
    OutlinedTextField(
        cashText, { v -> cashText = v.filter { it.isDigit() }.take(7) },
        label = { Text("Cash part (₹)") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
    )
    if (cashText.isNotEmpty()) {
        if (cash in 1 until due) Text("Rest to pay ${formatRupees(upi)}", style = MaterialTheme.typography.headlineSmall, color = Navy)
        else Text("Cash part must be more than ₹0 and less than ${formatRupees(due)}", color = Danger)
    }
    Text("How is the rest paid?", color = Navy, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (online) RoyalChip("Online", rest == PayMode.Upi) { offline = false }
        if (offlineQr) RoyalChip("Offline (stall QR)", rest == PayMode.Offline) { offline = true }
    }
    SaffronButton("Next: collect ${if (cash in 1 until due) formatRupees(upi) else ""}", enabled = cash in 1 until due && session.canRecordSale && !session.busy && (online || offlineQr),
        onClick = { onNext(cash, rest) }, icon = Icons.Filled.QrCode2)
    TextButton(onClick = onBack) { Text("Back to books") }
}

@Composable
internal fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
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

/** Draw a scannable QR from a UPI payload — local, ~instant, no banner download. */
private fun encodeQrBitmap(payload: String, size: Int = 512): Bitmap {
    val bits = com.google.zxing.qrcode.QRCodeWriter().encode(
        payload,
        com.google.zxing.BarcodeFormat.QR_CODE,
        size,
        size,
        mapOf(com.google.zxing.EncodeHintType.MARGIN to 1)
    )
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        val row = y * size
        for (x in 0 until size) pixels[row + x] = if (bits[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
    return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
        it.setPixels(pixels, 0, size, 0, 0, size, size)
    }
}

/**
 * Fallback when the server could not extract a UPI payload: crop Razorpay's tall branded PNG
 * to the QR matrix using measured Collect Now fractions (fast — no per-pixel scan).
 */
private fun cropQrMatrix(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    if (w < 80 || h < 80) return src
    if (kotlin.math.abs(w - h) <= w / 10) return src // already square
    val left = (w * 0.20f).toInt()
    val top = (h * 0.39f).toInt()
    val side = (w * 0.60f).toInt().coerceAtMost(h - top).coerceAtMost(w - left)
    return Bitmap.createBitmap(src, left, top, side, side)
}

@Composable
private fun RazorpayScreen(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    cashPaise: Long,
    onDone: (saleId: String?, paidPaise: Long) -> Unit,
    onCash: () -> Unit,
    onStallQr: () -> Unit,
    onBack: () -> Unit
) {
    var order by remember { mutableStateOf<JSONObject?>(null) }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    var secondsLeft by remember { mutableStateOf(0L) }
    var createError by remember { mutableStateOf<String?>(null) }
    /** True from the first moment: the screen must not say "couldn't create" before it has even asked. */
    var creating by remember { mutableStateOf(true) }
    val status = order?.optString("status").orEmpty()
    val hasStallQr = stallQr(session, session.stallId) != null
    val amount = order?.optLong("amountPaise")?.takeIf { it > 0 } ?: (session.cartEstimatePaise - cashPaise)

    fun startOrder() {
        val shift = session.openShift
        if (shift == null) { creating = false; return }
        createError = null
        creating = true
        run {
            try {
                val body = JSONObject().put("requestId", newRequestId()).put("locationId", session.stallId)
                    .put("shiftId", shift.getString("id")).put("lines", cartLinesJson(session)).withCartExtras(session)
                if (cashPaise > 0) body.put("cashPaise", cashPaise)
                order = submit("/payments/razorpay/start", body)
            } catch (e: Exception) {
                createError = e.message?.substringBefore(" (HTTP")?.ifBlank { null }
                    ?: "Razorpay could not create a QR"
                throw e
            } finally { creating = false }
        }
    }
    // run() ignores a second job while one is going (stock refresh), so wait for it instead of losing the request.
    LaunchedEffect(Unit) { while (session.busy) delay(50); startOrder() }
    // Only the first answer carries the QR text; the status checks after it do not, so keep it or the drawn QR is thrown away.
    var payload by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(order) { order?.optString("qrPayload").orEmpty().takeIf { it.startsWith("upi://") }?.let { payload = it } }
    val url = order?.optString("qrImageUrl").orEmpty()
    LaunchedEffect(payload, url) {
        payload?.let { text ->
            qr = withContext(Dispatchers.Default) { runCatching { encodeQrBitmap(text) }.getOrNull() }
            return@LaunchedEffect
        }
        if (url.isBlank() || url == "null") return@LaunchedEffect
        qr = withContext(Dispatchers.IO) {
            runCatching {
                val raw = URL(url).openStream().use { BitmapFactory.decodeStream(it) } ?: return@runCatching null
                runCatching { cropQrMatrix(raw) }.getOrDefault(raw)
            }.getOrNull()
        }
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

    when (status) {
        "" -> if (creating) {
            Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(formatRupees(amount), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = Navy)
                Spacer(Modifier.height(16.dp))
                Muted("Creating QR…")
            }
        } else {
            Text(createError ?: "Couldn't create the Razorpay QR.", color = Danger, fontWeight = FontWeight.Medium)
            Muted("Use Cash or Offline until Online works again.")
            Button(enabled = session.pending.isEmpty() && !session.busy, onClick = { startOrder() }, modifier = Modifier.fillMaxWidth()) { Text("Try Razorpay again") }
            if (hasStallQr) OutlinedButton(onClick = onStallQr, modifier = Modifier.fillMaxWidth()) { Text("Use Offline (stall QR) instead") }
            OutlinedButton(onClick = onCash, modifier = Modifier.fillMaxWidth()) { Text("Take cash instead") }
            TextButton(onClick = onBack) { Text("Back to books") }
        }
        "pending" -> Column(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(formatRupees(amount), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = Navy)
            if (cashPaise > 0) Muted("Also take ${formatRupees(cashPaise)} cash")
            // Swiggy-style: white pad + QR matrix only (branding cropped away).
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                shadowElevation = 1.dp,
                modifier = Modifier.fillMaxWidth(0.78f)
            ) {
                Box(Modifier.padding(12.dp), contentAlignment = Alignment.Center) {
                    qr?.let {
                        Image(
                            it.asImageBitmap(),
                            contentDescription = "UPI QR code",
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                        )
                    } ?: Muted("Loading QR…")
                }
            }
            Text("Scan with any UPI app", style = MaterialTheme.typography.titleMedium, color = Navy, fontWeight = FontWeight.SemiBold)
            Text(
                "Waiting ${secondsLeft / 60}:${"%02d".format(secondsLeft % 60)}",
                color = SaffronDeep,
                fontWeight = FontWeight.Medium
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !session.busy, onClick = { cancel(onCash) }, modifier = Modifier.weight(1f)) { Text("Switch to cash") }
                TextButton(enabled = !session.busy, onClick = { cancel(onBack) }, modifier = Modifier.weight(1f)) { Text("Cancel") }
            }
        }
        "paid" -> {
            // The green strip on the Sell screen has the receipt: nothing to press here.
            LaunchedEffect(Unit) { delay(1400); onDone(order?.optString("saleId")?.takeIf { it.isNotBlank() && it != "null" }, order?.optLong("amountPaise") ?: 0L) }
            Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SuccessBurst()
                Text("Paid ${formatRupees(order!!.optLong("amountPaise"))}", style = MaterialTheme.typography.headlineMedium, color = Success, fontWeight = FontWeight.Bold)
            }
        }
        "needs_review" -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Payment received but the sale couldn't be recorded.", color = Danger, fontWeight = FontWeight.Medium)
            Muted(order!!.optString("reviewReason") + ". Admin will resolve it. Don't take the money again.")
            Button(onClick = { onDone(null, 0) }, modifier = Modifier.fillMaxWidth()) { Text("Done: new sale") }
        }
        "expired" -> {
            Text("QR expired without payment.", color = Danger)
            TextButton(onClick = onBack) { Text("Back to books") }
        }
        "cancelled" -> {
            Muted("Payment cancelled.")
            TextButton(onClick = onBack) { Text("Back to books") }
        }
        else -> TextButton(onClick = onBack) { Text("Back to books") }
    }
}

/** Bank/card EMI via Razorpay Payment Link — customer scans the link QR and chooses an EMI plan on their phone. */
@Composable
private fun EmiScreen(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    onDone: (saleId: String?) -> Unit,
    onCash: () -> Unit,
    onUpi: () -> Unit,
    onBack: () -> Unit
) {
    var order by remember { mutableStateOf<JSONObject?>(null) }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    var secondsLeft by remember { mutableStateOf(0L) }
    var createError by remember { mutableStateOf<String?>(null) }
    /** True from the first moment: the screen must not say "couldn't create" before it has even asked. */
    var creating by remember { mutableStateOf(true) }
    val status = order?.optString("status").orEmpty()
    val amount = order?.optLong("amountPaise")?.takeIf { it > 0 } ?: session.cartEstimatePaise

    fun startOrder() {
        val shift = session.openShift
        if (shift == null) { creating = false; return }
        createError = null
        creating = true
        run {
            try {
                val body = JSONObject().put("requestId", newRequestId()).put("locationId", session.stallId)
                    .put("shiftId", shift.getString("id")).put("lines", cartLinesJson(session)).withCartExtras(session)
                order = submit("/payments/razorpay/emi/start", body)
            } catch (e: Exception) {
                createError = e.message?.substringBefore(" (HTTP")?.ifBlank { null }
                    ?: "Could not create EMI payment link"
                throw e
            } finally { creating = false }
        }
    }
    // run() ignores a second job while one is going (stock refresh), so wait for it instead of losing the request.
    LaunchedEffect(Unit) { while (session.busy) delay(50); startOrder() }
    val link = order?.optString("paymentLinkUrl").orEmpty().takeIf { it.startsWith("http") }
    LaunchedEffect(link) {
        if (link == null) return@LaunchedEffect
        qr = withContext(Dispatchers.Default) { runCatching { encodeQrBitmap(link) }.getOrNull() }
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

    when (status) {
        "" -> if (creating) {
            Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(formatRupees(amount), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = Navy)
                Spacer(Modifier.height(16.dp))
                Muted("Creating EMI link…")
            }
        } else {
            Text(createError ?: "Couldn't create the EMI payment link.", color = Danger, fontWeight = FontWeight.Medium)
            Muted("Use UPI or cash, or ask admin to enable Razorpay EMI.")
            Button(enabled = session.pending.isEmpty() && !session.busy, onClick = { startOrder() }, modifier = Modifier.fillMaxWidth()) { Text("Try EMI again") }
            OutlinedButton(onClick = onUpi, modifier = Modifier.fillMaxWidth()) { Text("Switch to UPI") }
            OutlinedButton(onClick = onCash, modifier = Modifier.fillMaxWidth()) { Text("Take cash instead") }
            TextButton(onClick = onBack) { Text("Back to books") }
        }
        "pending" -> Column(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("EMI payment", style = MaterialTheme.typography.titleLarge, color = Navy, fontWeight = FontWeight.Bold)
            Text(formatRupees(amount), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = Navy)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                shadowElevation = 1.dp,
                modifier = Modifier.fillMaxWidth(0.78f)
            ) {
                Box(Modifier.padding(12.dp), contentAlignment = Alignment.Center) {
                    qr?.let {
                        Image(
                            it.asImageBitmap(),
                            contentDescription = "EMI payment link QR",
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                        )
                    } ?: Muted("Loading QR…")
                }
            }
            Text("Customer scans → opens link → chooses EMI", style = MaterialTheme.typography.titleMedium, color = Navy, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Muted(link ?: "")
            Text(
                "Waiting ${secondsLeft / 60}:${"%02d".format(secondsLeft % 60)}",
                color = SaffronDeep,
                fontWeight = FontWeight.Medium
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !session.busy, onClick = { cancel(onUpi) }, modifier = Modifier.weight(1f)) { Text("Switch to UPI") }
                TextButton(enabled = !session.busy, onClick = { cancel(onBack) }, modifier = Modifier.weight(1f)) { Text("Cancel") }
            }
        }
        "paid" -> {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Success.copy(alpha = 0.12f))) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("EMI paid ${formatRupees(order!!.optLong("amountPaise"))}", style = MaterialTheme.typography.headlineSmall, color = Success, fontWeight = FontWeight.Bold)
                    Muted("Confirmed by Razorpay")
                }
            }
            order?.optString("saleId")?.takeIf { it.isNotBlank() && it != "null" }?.let { ShareReceiptButtons(session, it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onDone(order?.optString("saleId")?.takeIf { it.isNotBlank() && it != "null" }) }, modifier = Modifier.weight(1f)) { Text("View receipt") }
                Button(onClick = { onDone(null) }, modifier = Modifier.weight(1f)) { Text("New sale") }
            }
        }
        "needs_review" -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Payment received but the sale couldn't be recorded.", color = Danger, fontWeight = FontWeight.Medium)
            Muted(order!!.optString("reviewReason") + ". Admin will resolve it. Don't take the money again.")
            Button(onClick = { onDone(null) }, modifier = Modifier.fillMaxWidth()) { Text("Done: new sale") }
        }
        "expired" -> {
            Text("EMI link expired without payment.", color = Danger)
            TextButton(onClick = onBack) { Text("Back to books") }
        }
        "cancelled" -> {
            Muted("EMI payment cancelled.")
            TextButton(onClick = onBack) { Text("Back to books") }
        }
        else -> TextButton(onClick = onBack) { Text("Back to books") }
    }
}
