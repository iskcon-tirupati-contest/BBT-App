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

/**
 * Free items paid from the extra at maximum prices: default offers (poster, magazine) first, then anything scanned or
 * picked from the stall's stock that still fits. What is not used becomes a donation.
 */
@Composable
internal fun OffersCard(session: LiveSession, onScan: () -> Unit) {
    val pool = session.offerPoolPaise
    val left = session.offerLeftPaise
    var open by remember { mutableStateOf(session.offers.isNotEmpty()) }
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
            Row(Modifier.clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Gold, SaffronDeep))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.CardGiftcard, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Free gifts", color = Navy, fontWeight = FontWeight.Bold)
                    Muted(if (pool > 0) "${formatRupees(left)} left of ${formatRupees(pool)}" else "Sell a book at its full price to give free gifts")
                }
            }
            if (pool > 0 && open) {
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
