package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

@Composable
fun SellTab(
    session: LiveSession,
    onRefresh: () -> Unit,
    onSubmitSale: (JSONObject) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var payment by remember { mutableStateOf("cash") }
    var qr by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var qtyDraft by remember { mutableStateOf(mutableMapOf<String, Int>()) }

    val reason = session.shiftUnavailableReason
    val validQrs = session.qrs.filter {
        it.optString("location_id") == session.stallId && it.optString("purpose") == "books"
    }
    val filtered = session.stallStock.filter { row ->
        if (search.isBlank()) true
        else listOf("title", "language", "sku", "isbn").any { k ->
            row.optString(k).contains(search, ignoreCase = true)
        }
    }

    val cartOk = session.cart.isNotEmpty() &&
        session.cart.all { it.quantity > 0 && it.quantity <= it.stockQty && it.pricePaise > 0 } &&
        (payment == "cash" || validQrs.any { it.optString("id") == qr })

    val checkoutEnabled = session.canRecordSale && cartOk && !session.busy

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Sell", style = MaterialTheme.typography.headlineMedium)
        ShiftStatusBanner(shift = session.openShift, reason = reason, assigned = session.assignedToShift)

        if (session.stallId.isEmpty()) {
            Text("Select a stall on Home first.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            return
        }

        OutlinedTextField(
            search,
            { search = it },
            label = { Text("Search title, language, SKU, ISBN") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (search.isNotEmpty()) {
            TextButton(onClick = { search = "" }) { Text("Clear search") }
        }

        Text("Available stock", style = MaterialTheme.typography.titleMedium)
        if (filtered.isEmpty()) {
            Text("No matching stock", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        filtered.forEach { row ->
            val bookId = row.optString("book_id")
            val qty = row.optInt("quantity")
            val price = effectivePricePaise(row)
            val unpriced = price <= 0
            val draft = qtyDraft[bookId] ?: 1
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(
                    "${row.optString("title")} • ${row.optString("language")}",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    "SKU ${row.optString("sku")} • ISBN ${row.optString("isbn")} • Stock $qty • " +
                        if (unpriced) "Price not set" else formatRupees(price),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (unpriced) Danger else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = draft > 1,
                        onClick = { qtyDraft = qtyDraft.toMutableMap().also { it[bookId] = draft - 1 } }
                    ) { Text("−") }
                    Text("$draft")
                    OutlinedButton(
                        enabled = draft < qty,
                        onClick = { qtyDraft = qtyDraft.toMutableMap().also { it[bookId] = draft + 1 } }
                    ) { Text("+") }
                    Button(
                        enabled = session.canRecordSale && !unpriced && qty > 0 && draft in 1..qty,
                        onClick = {
                            session.addOrUpdateCart(
                                CartLine(
                                    bookId = bookId,
                                    title = row.optString("title"),
                                    language = row.optString("language"),
                                    pricePaise = price,
                                    stockQty = qty,
                                    quantity = draft
                                )
                            )
                        }
                    ) { Text(if (unpriced) "Price not set" else "Add") }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text("Cart", style = MaterialTheme.typography.titleMedium)
        if (session.cart.isEmpty()) {
            Text("Cart is empty", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            session.cart.forEachIndexed { index, line ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(line.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${formatRupees(line.pricePaise)} × ${line.quantity} = ${formatRupees(line.pricePaise.toLong() * line.quantity)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    OutlinedButton(onClick = {
                        if (line.quantity <= 1) session.cart.removeAt(index)
                        else session.cart[index] = line.copy(quantity = line.quantity - 1)
                    }) { Text("−") }
                    Text("${line.quantity}", modifier = Modifier.width(28.dp))
                    OutlinedButton(
                        enabled = line.quantity < line.stockQty,
                        onClick = { session.cart[index] = line.copy(quantity = line.quantity + 1) }
                    ) { Text("+") }
                    TextButton(onClick = { session.cart.removeAt(index) }) { Text("Remove") }
                }
            }
            Text(
                "Estimated total: ${formatRupees(session.cartEstimatePaise)} (server final)",
                style = MaterialTheme.typography.titleMedium
            )
        }

        Text("Payment", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = payment == "cash", onClick = { payment = "cash"; qr = "" }, label = { Text("Cash") })
            FilterChip(selected = payment == "upi", onClick = { payment = "upi" }, label = { Text("UPI") })
        }
        if (payment == "upi") {
            Text("Select stall PhonePe QR (purpose=books)")
            if (validQrs.isEmpty()) Text("No QR codes for this stall", color = Danger)
            validQrs.forEach { code ->
                OutlinedButton(onClick = { qr = code.optString("id") }) {
                    Text((if (qr == code.optString("id")) "✓ " else "") + code.optString("qr_identifier"))
                }
            }
        }

        Button(
            enabled = checkoutEnabled,
            onClick = { confirm = true },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Checkout") }

        if (!session.canRecordSale && reason != null) {
            Text("Cannot submit: $reason", color = Danger)
        }

        TextButton(onClick = onRefresh) { Text("Refresh stock") }
    }

    if (confirm) {
        val shift = session.openShift
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Confirm sale") },
            text = {
                Text(
                    "${session.cart.size} line(s) • ${payment.uppercase()} • est. ${formatRupees(session.cartEstimatePaise)}. Final price is calculated by server."
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirm = false
                    if (shift == null) return@Button
                    val body = JSONObject()
                        .put("requestId", UUID.randomUUID().toString())
                        .put("locationId", session.stallId)
                        .put("shiftId", shift.getString("id"))
                        .put("paymentMethod", payment)
                        .put(
                            "lines",
                            JSONArray().also { arr ->
                                session.cart.forEach { line ->
                                    arr.put(
                                        JSONObject()
                                            .put("bookId", line.bookId)
                                            .put("quantity", line.quantity)
                                    )
                                }
                            }
                        )
                    if (payment == "upi") body.put("qrCodeId", qr)
                    onSubmitSale(body)
                }) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }

    LiveSellBridge.lastSaleResponse?.let { saleOk ->
        AlertDialog(
            onDismissRequest = { LiveSellBridge.lastSaleResponse = null },
            title = { Text("Sale successful") },
            text = {
                Text("ID: ${saleOk.optString("id")}\nTotal: ${formatRupees(saleOk.optLong("totalPaise"))}")
            },
            confirmButton = {
                Button(onClick = { LiveSellBridge.lastSaleResponse = null }) { Text("OK") }
            }
        )
    }
}
