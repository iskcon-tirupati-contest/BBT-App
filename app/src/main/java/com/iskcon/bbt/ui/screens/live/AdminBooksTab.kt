package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@Composable
fun AdminBooksTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var priceFor by remember { mutableStateOf<String?>(null) }
    var priceRupees by remember { mutableStateOf("") }
    var editFor by remember { mutableStateOf<String?>(null) }
    var editTitle by remember { mutableStateOf("") }
    var editLanguage by remember { mutableStateOf("") }
    var editSku by remember { mutableStateOf("") }
    var editIsbn by remember { mutableStateOf("") }

    var showCreate by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var newLanguage by remember { mutableStateOf("") }
    var newSku by remember { mutableStateOf("") }
    var newIsbn by remember { mutableStateOf("") }
    var newPrice by remember { mutableStateOf("0") }

    val today = remember { LocalDate.now(ZoneId.of("Asia/Kolkata")).toString() }
    val filtered = session.books.filter { book ->
        if (search.isBlank()) true
        else listOf("title", "language", "sku", "isbn").any { k ->
            book.optString(k).contains(search, ignoreCase = true)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Books", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(
            search,
            { search = it },
            label = { Text("Search books") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text("${filtered.size} books", style = MaterialTheme.typography.titleSmall)

        OutlinedButton(
            onClick = { showCreate = !showCreate },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (showCreate) "Hide create form" else "Create book") }

        if (showCreate) {
            OutlinedTextField(newTitle, { newTitle = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(newLanguage, { newLanguage = it }, label = { Text("Language") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(newSku, { newSku = it }, label = { Text("SKU") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(newIsbn, { newIsbn = it }, label = { Text("ISBN (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                newPrice,
                { newPrice = it },
                label = { Text("Initial price (₹)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                enabled = !session.busy && newTitle.isNotBlank() && newLanguage.isNotBlank() && newSku.isNotBlank(),
                onClick = {
                    val paise = rupeesToPaise(newPrice) ?: 0
                    run {
                        val body = JSONObject()
                            .put("title", newTitle.trim())
                            .put("language", newLanguage.trim())
                            .put("sku", newSku.trim())
                            .put("pricePaise", paise)
                        if (newIsbn.isNotBlank()) body.put("isbn", newIsbn.trim())
                        request("/books", session.token, body)
                        session.message = "Book created: ${newTitle.trim()}"
                        newTitle = ""
                        newLanguage = ""
                        newSku = ""
                        newIsbn = ""
                        newPrice = "0"
                        showCreate = false
                        refreshAll()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save book") }
        }

        filtered.forEach { book ->
            val id = book.optString("id")
            val price = when {
                book.has("effective_price_paise") -> book.optInt("effective_price_paise")
                book.has("book_price_paise") -> book.optInt("book_price_paise")
                else -> book.optInt("price_paise")
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(book.optString("title"), style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${book.optString("language")} · SKU ${book.optString("sku")}" +
                            book.optString("isbn").takeIf { it.isNotBlank() }?.let { " · ISBN $it" }.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Price ${if (price > 0) formatRupees(price) else "unpriced"} · " +
                            "Godown ${book.optInt("godown_qty")} · Stall ${book.optInt("stall_qty")}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !session.busy && session.pending.isEmpty(),
                            onClick = {
                                priceFor = if (priceFor == id) null else id
                                editFor = null
                                priceRupees = if (price > 0) (price / 100.0).toString() else ""
                            }
                        ) { Text(if (priceFor == id) "Cancel price" else "Set price") }
                        OutlinedButton(
                            enabled = !session.busy && session.pending.isEmpty(),
                            onClick = {
                                editFor = if (editFor == id) null else id
                                priceFor = null
                                editTitle = book.optString("title")
                                editLanguage = book.optString("language")
                                editSku = book.optString("sku")
                                editIsbn = book.optString("isbn")
                            }
                        ) { Text(if (editFor == id) "Cancel edit" else "Edit") }
                    }

                    if (priceFor == id) {
                        OutlinedTextField(
                            priceRupees,
                            { priceRupees = it },
                            label = { Text("Price (₹)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            enabled = !session.busy && session.pending.isEmpty(),
                            onClick = {
                                val paise = rupeesToPaise(priceRupees)
                                if (paise == null || paise < 1) {
                                    session.message = "Enter a valid price in rupees"
                                    return@Button
                                }
                                run {
                                    submit(
                                        "/books/price",
                                        JSONObject()
                                            .put("requestId", UUID.randomUUID().toString())
                                            .put("bookId", id)
                                            .put("pricePaise", paise)
                                            .put("effectiveFrom", today)
                                    )
                                    session.message = "Price set for ${book.optString("title")}"
                                    priceFor = null
                                    refreshAll()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Save price") }
                    }

                    if (editFor == id) {
                        OutlinedTextField(editTitle, { editTitle = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(editLanguage, { editLanguage = it }, label = { Text("Language") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(editSku, { editSku = it }, label = { Text("SKU") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(editIsbn, { editIsbn = it }, label = { Text("ISBN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(
                            enabled = !session.busy && session.pending.isEmpty() &&
                                editTitle.isNotBlank() && editLanguage.isNotBlank() && editSku.isNotBlank(),
                            onClick = {
                                run {
                                    submit(
                                        "/books/update",
                                        JSONObject()
                                            .put("requestId", UUID.randomUUID().toString())
                                            .put("bookId", id)
                                            .put("title", editTitle.trim())
                                            .put("language", editLanguage.trim())
                                            .put("sku", editSku.trim())
                                            .put("isbn", editIsbn.trim().ifBlank { JSONObject.NULL })
                                    )
                                    session.message = "Book updated"
                                    editFor = null
                                    refreshAll()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Save details") }
                    }
                }
            }
        }

        TextButton(onClick = { run { refreshAll() } }) { Text("Refresh") }
    }
}
