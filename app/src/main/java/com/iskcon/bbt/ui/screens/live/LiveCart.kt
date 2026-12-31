package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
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

/** How the customer pays for the cart. Upi = Online (Razorpay confirms it); Offline = the stall's own QR, confirmed by the seller. */
internal enum class PayMode { None, Cash, Upi, Offline, Mixed, Emi }

private val discountReasons = listOf("Bulk purchase", "Devotee", "Damaged copy", "Festival offer", "Manager approved")

/**
 * Cart review, shown instead of the catalogue: each book with − qty + and remove, "add more" and "scan more",
 * a discount card and the bill. The pay panel sits under it ([CheckoutPanel]).
 */
@Composable
internal fun CartReview(session: LiveSession, onAddMore: () -> Unit, onScanMore: () -> Unit, onScanOffer: () -> Unit) {
    var confirmClear by remember { mutableStateOf(false) }
    val books = session.cart.sumOf { it.quantity }

    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onAddMore) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to books", tint = Navy) }
        Column(Modifier.weight(1f)) {
            Text("Checkout", style = MaterialTheme.typography.titleLarge, color = Navy)
            Muted("$books ${if (books == 1) "book" else "books"} • ${session.cart.size} ${if (session.cart.size == 1) "title" else "titles"}")
        }
        TextButton(onClick = { confirmClear = true }) { Text("Clear", color = Danger) }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = onAddMore, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, GoldSoft)) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = SaffronDeep, modifier = Modifier.size(18.dp))
            Text(" Add books", color = Navy)
        }
        OutlinedButton(onClick = onScanMore, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, GoldSoft)) {
            Icon(Icons.Filled.QrCodeScanner, contentDescription = null, tint = SaffronDeep, modifier = Modifier.size(18.dp))
            Text(" Scan more", color = Navy)
        }
    }

    session.cart.toList().forEachIndexed { index, line ->
        CartLineCard(
            line,
            modifier = Modifier.staggerIn(index.coerceAtMost(6), 40),
            onLess = {
                val i = session.cart.indexOfFirst { it.bookId == line.bookId }
                if (i >= 0) { val l = session.cart[i]; if (l.quantity <= 1) session.cart.removeAt(i) else session.cart[i] = l.copy(quantity = l.quantity - 1) }
            },
            onMore = {
                val i = session.cart.indexOfFirst { it.bookId == line.bookId }
                if (i >= 0) { val l = session.cart[i]; if (l.quantity + session.offerQty(l.bookId) < l.stockQty) session.cart[i] = l.copy(quantity = l.quantity + 1) }
            },
            onRemove = { session.cart.removeAll { it.bookId == line.bookId } },
            onPrice = { max ->
                val i = session.cart.indexOfFirst { it.bookId == line.bookId }
                if (i >= 0) session.cart[i] = session.cart[i].copy(useMax = max)
            }
        )
    }

    DiscountCard(session)
    if (session.cart.any { it.hasRange }) OffersCard(session, onScanOffer)
    CustomerCard(session)
    BillSummary(session)
    Spacer(Modifier.height(4.dp))

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear this sale?") },
        text = { Text("All $books books and any discount will be removed from the cart.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; session.clearCart() }) { Text("Clear", color = Danger) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Keep") } }
    )
}

@Composable
private fun CartLineCard(line: CartLine, modifier: Modifier, onLess: () -> Unit, onMore: () -> Unit, onRemove: () -> Unit, onPrice: (Boolean) -> Unit) {
    Card(
        modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(0.6.dp, GoldSoft),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BookTile(line.title, line.language, size = 56.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(line.title, style = MaterialTheme.typography.titleMedium, color = Navy, maxLines = 2)
                LanguagePill(line.language)
                Text("${formatRupees(line.pricePaise)} each", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatRupees(line.pricePaise.toLong() * line.quantity), style = MaterialTheme.typography.titleMedium, color = Navy, fontWeight = FontWeight.Bold)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = onRemove, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove ${line.title}", tint = Danger)
                }
                // Swiggy-style pill stepper
                Row(
                    Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, Saffron, RoundedCornerShape(12.dp)).background(SaffronSoft.copy(alpha = 0.5f)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(34.dp).bouncyClick(onClick = onLess), contentAlignment = Alignment.Center) {
                        Icon(if (line.quantity <= 1) Icons.Filled.DeleteOutline else Icons.Filled.Remove, contentDescription = "Less", tint = SaffronDeep, modifier = Modifier.size(18.dp))
                    }
                    Text("${line.quantity}", color = Navy, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.width(26.dp))
                    Box(Modifier.size(34.dp).bouncyClick(enabled = line.quantity < line.stockQty, onClick = onMore), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Add, contentDescription = "More", tint = if (line.quantity < line.stockQty) SaffronDeep else Color(0xFFCDBFA9), modifier = Modifier.size(18.dp))
                    }
                }
                if (line.quantity >= line.stockQty) Text("Max stock", style = MaterialTheme.typography.labelSmall, color = Danger)
            }
        }
        if (line.hasRange) Row(
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            RoyalChip("Min ${formatRupees(line.minPaise)}", !line.useMax) { onPrice(false) }
            RoyalChip("Max ${formatRupees(line.maxPaise)}", line.useMax) { onPrice(true) }
            if (line.useMax) Text("+${formatRupees(line.extraPaise)} offers", color = Success, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** "Add discount" card: amount in ₹ or %, quick % chips, a reason (required), limited to the person's role limit. */
@Composable
private fun DiscountCard(session: LiveSession) {
    val gross = session.cartGrossPaise
    val maxPaise = gross * session.discountMaxPct / 100
    val applied = session.cartDiscountPaise
    var open by remember { mutableStateOf(false) }
    var percentMode by remember { mutableStateOf(false) }
    var amountText by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf(session.discountReason) }

    val entered: Long = amountText.toLongOrNull()?.let { if (percentMode) gross * it.coerceAtMost(100) / 100 else it * 100 } ?: 0L
    val tooMuch = entered > maxPaise || (entered >= gross && gross > 0)
    val canApply = entered > 0 && !tooMuch

    Card(
        Modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = if (applied > 0) Success.copy(alpha = 0.07f) else Color.White),
        border = BorderStroke(if (applied > 0) 1.dp else 0.6.dp, if (applied > 0) Success.copy(alpha = 0.5f) else GoldSoft)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().clickable(enabled = session.discountMaxPct > 0) { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Gold, SaffronDeep))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.LocalOffer, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    if (applied > 0) {
                        Text("Discount ${formatRupees(applied)} applied", color = Success, fontWeight = FontWeight.Bold)
                        Muted(session.discountReason)
                    } else {
                        Text(if (session.discountMaxPct > 0) "Add discount" else "Discount not allowed", color = Navy, fontWeight = FontWeight.Bold)
                        Muted(if (session.discountMaxPct > 0) "Up to ${session.discountMaxPct}% (${formatRupees(maxPaise)}) • reason optional" else "Ask the stall manager")
                    }
                }
                if (applied > 0) TextButton(onClick = { session.discountPaise = 0; session.discountReason = ""; amountText = ""; open = false }) { Text("Remove", color = Danger) }
                else if (session.discountMaxPct > 0) Icon(if (open) Icons.Filled.Close else Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Navy)
            }
            AnimatedVisibility(open && applied == 0L, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RoyalChip("₹ Amount", !percentMode) { percentMode = false; amountText = "" }
                        RoyalChip("% Percent", percentMode) { percentMode = true; amountText = "" }
                    }
                    OutlinedTextField(
                        amountText, { v -> amountText = v.filter { it.isDigit() }.take(if (percentMode) 3 else 6) },
                        label = { Text(if (percentMode) "Discount %" else "Discount ₹") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                        isError = tooMuch,
                        supportingText = {
                            when {
                                tooMuch -> Text("More than your limit (${formatRupees(maxPaise)})", color = Danger)
                                entered > 0 -> Text("Customer pays ${formatRupees(gross - entered)}")
                                else -> {}
                            }
                        }
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15, 20, 25).filter { it <= session.discountMaxPct }.forEach { p ->
                            RoyalChip("$p%", percentMode && amountText == "$p") { percentMode = true; amountText = "$p" }
                        }
                    }
                    Text("Reason (optional)", style = MaterialTheme.typography.labelLarge, color = Navy)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        discountReasons.forEach { r -> RoyalChip(r, reason == r) { reason = r } }
                    }
                    OutlinedTextField(reason, { reason = it.take(200) }, label = { Text("Or type a reason") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    SaffronButton(
                        if (entered > 0 && !tooMuch) "Apply ${formatRupees(entered)} off" else "Apply discount",
                        enabled = canApply,
                        onClick = { session.discountPaise = entered; session.discountReason = reason.trim(); open = false },
                        icon = Icons.Filled.LocalOffer
                    )
                }
            }
        }
    }
}

/**
 * Free items paid from the extra at maximum prices: default offers (poster, magazine) first, then anything scanned or
 * picked from the stall's stock that still fits. What is not used becomes a donation.
 */
@Composable
private fun OffersCard(session: LiveSession, onScan: () -> Unit) {
    val pool = session.offerPoolPaise
    val left = session.offerLeftPaise
    var browse by remember { mutableStateOf(false) }
    val stall = session.stallStock
    // Default offers appear even with no stock here, so the seller sees why they can't be given.
    val stallIds = stall.map { it.optString("book_id") }.toSet()
    val defaults = stall.filter { it.optBoolean("offer_item") } +
        session.books.filter { it.optBoolean("offer_item") && it.optString("id") !in stallIds }
            .map { JSONObject(it.toString()).put("book_id", it.optString("id")).put("quantity", 0) }
    val defaultIds = defaults.map { it.optString("book_id") }.toSet()
    val picked = stall.filter { r -> r.optString("book_id") !in defaultIds && session.offerQty(r.optString("book_id")) > 0 }
    Card(
        Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = if (pool > 0) Color(0xFFFFFAEE) else Color.White),
        border = BorderStroke(if (pool > 0) 1.dp else 0.6.dp, if (pool > 0) Gold else GoldSoft)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Gold, SaffronDeep))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.CardGiftcard, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Available offers", color = Navy, fontWeight = FontWeight.Bold)
                    Muted(if (pool > 0) "${formatRupees(left)} left of ${formatRupees(pool)}" else "Choose the Max price on a book to unlock free items")
                }
            }
            if (pool > 0) {
                (defaults.sortedBy { effectivePricePaise(it) } + picked).forEach { row -> OfferRow(session, row) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onScan, enabled = left > 0, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, GoldSoft)) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, tint = SaffronDeep, modifier = Modifier.size(18.dp))
                        Text(" Scan item", color = Navy)
                    }
                    OutlinedButton(onClick = { browse = !browse }, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, GoldSoft)) {
                        Text(if (browse) "Hide list" else "Pick item", color = Navy)
                    }
                }
                if (browse) {
                    val fits = stall.filter { r ->
                        val id = r.optString("book_id")
                        id !in defaultIds && session.offerQty(id) == 0 && effectivePricePaise(r) in 1..left && r.optInt("quantity") > session.cartQty(id)
                    }.sortedByDescending { effectivePricePaise(it) }.take(20)
                    if (fits.isEmpty()) Muted("Nothing else at this stall costs ${formatRupees(left)} or less")
                    fits.forEach { row -> OfferRow(session, row) }
                }
                if (session.donationPaise > 0) Text("${formatRupees(session.donationPaise)} not used will be recorded as a donation", color = Success, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun OfferRow(session: LiveSession, row: JSONObject) {
    val id = row.optString("book_id")
    val price = effectivePricePaise(row)
    val stock = row.optInt("quantity")
    val n = session.offerQty(id)
    val room = session.cartQty(id) + n < stock
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(row.optString("title"), color = Navy, fontWeight = FontWeight.Medium, maxLines = 2)
            if (stock <= 0) Text("${formatRupees(price)} • no stock at this stall", color = Danger, style = MaterialTheme.typography.bodySmall)
            else Muted("${formatRupees(price)} • ${row.optString("language")}")
        }
        StepButton(Icons.Filled.Remove, "Less ${row.optString("title")}", filled = false, enabled = n > 0) { session.lessOffer(id) }
        Text("$n", style = MaterialTheme.typography.titleMedium, color = Navy, textAlign = TextAlign.Center, modifier = Modifier.width(26.dp))
        StepButton(Icons.Filled.Add, "Add ${row.optString("title")}", filled = true, enabled = room && price in 1..session.offerLeftPaise) { session.addOffer(row) }
    }
}

/** Optional customer name and mobile; the mobile lets the seller send the receipt on WhatsApp after the sale. */
@Composable
private fun CustomerCard(session: LiveSession) {
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.6.dp, GoldSoft)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Customer (optional)", style = MaterialTheme.typography.titleMedium, color = Navy, fontWeight = FontWeight.Bold)
            OutlinedTextField(session.customerName, { session.customerName = it.take(100) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                session.customerPhone, { v -> session.customerPhone = v.filter { it.isDigit() }.let { d -> if (d.length == 12 && d.startsWith("91")) d.drop(2) else d.take(10) } },
                label = { Text("Mobile number") }, prefix = { Text("+91 ") }, singleLine = true, isError = !session.customerPhoneOk,
                supportingText = { if (!session.customerPhoneOk) Text("Enter all 10 digits, or leave it empty", color = Danger) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Everything on the bill: each title, free offers, discount, donation and the grand total. */
@Composable
private fun BillSummary(session: LiveSession) {
    val gross = session.cartGrossPaise
    val discount = session.cartDiscountPaise
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.6.dp, GoldSoft)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Summary", style = MaterialTheme.typography.titleMedium, color = Navy, fontWeight = FontWeight.Bold)
            session.cart.forEach { BillRow("${it.title} (${it.language}) × ${it.quantity}", formatRupees(it.pricePaise.toLong() * it.quantity)) }
            session.offers.forEach { BillRow("Offer: ${it.title} × ${it.quantity}", "FREE", Success) }
            HorizontalDivider(color = GoldSoft)
            BillRow("Books total (${session.cart.sumOf { it.quantity }})", formatRupees(gross))
            if (discount > 0) BillRow("Discount", "−" + formatRupees(discount), Success)
            if (session.donationPaise > 0) BillRow("Donation (included in the total)", formatRupees(session.donationPaise))
            HorizontalDivider(color = GoldSoft)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Grand total", style = MaterialTheme.typography.titleMedium, color = Navy, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (discount > 0) Text(formatRupees(gross) + "  ", color = MaterialTheme.colorScheme.onSurfaceVariant, textDecoration = TextDecoration.LineThrough)
                AnimatedRupees(session.cartEstimatePaise, MaterialTheme.typography.titleLarge, Navy, fontWeight = FontWeight.Bold)
            }
            if (discount > 0) Surface(color = Success.copy(alpha = 0.1f), shape = RoundedCornerShape(10.dp)) {
                Text("Customer saves ${formatRupees(discount)} on this sale", color = Success, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
            }
        }
    }
}

@Composable
private fun BillRow(label: String, value: String, color: Color = Navy) {
    Row {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Text(value, color = color, fontWeight = FontWeight.Medium)
    }
}

/** Green bar under the catalogue, like a food-app basket: "3 books • ₹1,050   View cart →". */
@Composable
internal fun ViewCartBar(session: LiveSession, onOpen: () -> Unit) {
    val books = session.cart.sumOf { it.quantity }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).bouncyClick(onClick = onOpen)
            .shadow(10.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(listOf(Success, Color(0xFF167A42))))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.ShoppingCart, contentDescription = null, tint = Color.White)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text("$books ${if (books == 1) "book" else "books"} • ${formatRupees(session.cartEstimatePaise)}", color = Color.White, fontWeight = FontWeight.Bold)
            Text(if (session.cartDiscountPaise > 0) "Discount ${formatRupees(session.cartDiscountPaise)} applied" else "Review, change quantities, discount", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
        }
        Text("View cart", color = Color.White, fontWeight = FontWeight.Bold)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Color.White)
    }
}

/** Pay panel under the cart: Online / Offline / Cash / Mixed (and EMI when the server has it on) and the Complete Sale button. */
@Composable
internal fun CheckoutPanel(session: LiveSession, ready: Boolean, onPay: (PayMode) -> Unit) {
    val total = session.cartEstimatePaise
    val online = session.razorpayEnabled && !session.offline
    val offlineQr = stallQr(session, session.stallId) != null
    val emiOk = online && session.emiEnabled && total >= session.emiMinPaise
    fun can(m: PayMode) = when (m) { PayMode.Upi -> online; PayMode.Offline -> offlineQr; PayMode.Mixed -> online || offlineQr; PayMode.Emi -> emiOk; else -> true }
    var picked by remember { mutableStateOf<PayMode?>(null) }
    // Until the seller chooses (or when the choice stops working): the first one that works.
    val pay = picked?.takeIf(::can) ?: listOf(PayMode.Upi, PayMode.Offline, PayMode.Cash).first(::can)
    Surface(
        color = Color.White, shadowElevation = 14.dp,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        border = BorderStroke(0.8.dp, GoldSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, GoldSoft, RoundedCornerShape(12.dp))) {
                PayOption(Icons.Filled.Wifi, "Online", pay == PayMode.Upi, Modifier.weight(1f), can(PayMode.Upi)) { picked = PayMode.Upi }
                PayOption(Icons.Filled.QrCode2, "Offline", pay == PayMode.Offline, Modifier.weight(1f), can(PayMode.Offline)) { picked = PayMode.Offline }
                PayOption(Icons.Filled.Payments, "Cash", pay == PayMode.Cash, Modifier.weight(1f)) { picked = PayMode.Cash }
                PayOption(Icons.AutoMirrored.Filled.CallSplit, "Mixed", pay == PayMode.Mixed, Modifier.weight(1f), can(PayMode.Mixed)) { picked = PayMode.Mixed }
            }
            if (!offlineQr) Text("Offline needs this stall's QR picture. The admin adds it under Stalls.", color = Muted2, style = MaterialTheme.typography.bodySmall)
            if (online && session.emiEnabled) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, GoldSoft, RoundedCornerShape(12.dp))) {
                    PayOption(Icons.Filled.CreditCard, if (emiOk) "EMI (card)" else "EMI (min ${formatRupees(session.emiMinPaise)})", pay == PayMode.Emi, Modifier.weight(1f), enabled = emiOk) { picked = PayMode.Emi }
                }
            }
            SaffronButton("Complete Sale (${formatRupees(total)})", enabled = ready, onClick = { onPay(pay) })
        }
    }
}

@Composable
private fun PayOption(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val bg = when {
        !enabled -> Color(0xFFF3EFE6)
        selected -> Navy
        else -> Color.White
    }
    val fg = when {
        !enabled -> Navy.copy(alpha = 0.35f)
        selected -> Color.White
        else -> Navy
    }
    Column(
        modifier.height(56.dp).background(bg).clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = if (selected && enabled) Gold else fg)
        Text(label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
