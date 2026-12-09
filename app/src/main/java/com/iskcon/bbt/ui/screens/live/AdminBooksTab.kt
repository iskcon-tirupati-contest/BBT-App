package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

private enum class BookFilter(val label: String) { All("All"), Unpriced("No price"), Godown("In godown"), Empty("Out of stock") }

private fun bookPrice(book: JSONObject): Int = when {
    book.has("effective_price_paise") -> book.optInt("effective_price_paise")
    book.has("book_price_paise") -> book.optInt("book_price_paise")
    else -> book.optInt("price_paise")
}

/** Books & prices: searchable lazy list; tap a book to edit details or schedule a price. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AdminBooksTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(BookFilter.All) }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var pricing by remember { mutableStateOf<JSONObject?>(null) }
    var creating by remember { mutableStateOf(false) }

    val books = session.books
    val filtered = remember(books, search, filter) {
        val q = search.trim()
        books.filter { b ->
            (q.isEmpty() || listOf("title", "language", "sku", "isbn").any { b.optString(it).contains(q, ignoreCase = true) }) &&
                when (filter) {
                    BookFilter.All -> true
                    BookFilter.Unpriced -> bookPrice(b) <= 0
                    BookFilter.Godown -> b.optInt("godown_qty") > 0
                    BookFilter.Empty -> b.optInt("godown_qty") + b.optInt("stall_qty") <= 0
                }
        }
    }
    val unpriced = remember(books) { books.count { bookPrice(it) <= 0 } }

    LazyColumn(Modifier.fillMaxSize().background(Ivory), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            RoyalHero(
                "Catalogue", "${books.size} titles",
                sub = if (unpriced > 0) "$unpriced without a price: sellers can't sell them" else "Every title has a price",
                figures = listOf(
                    "Godown units" to "%,d".format(books.sumOf { it.optInt("godown_qty") }),
                    "Stall units" to "%,d".format(books.sumOf { it.optInt("stall_qty") }),
                    "Languages" to books.map { it.optString("language") }.distinct().size.toString()
                )
            )
        }
        stickyHeader {
            Column(Modifier.fillMaxWidth().background(Ivory).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { CompactSearch(search, "Search title, SKU, ISBN, language") { search = it } }
                    Spacer(Modifier.width(8.dp))
                    Surface(shape = RoundedCornerShape(50), color = Saffron, shadowElevation = 3.dp, modifier = Modifier.bouncyClick { creating = true }) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Text(" Add", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BookFilter.values().forEach { f -> AdminChip(f.label, filter == f) { filter = f } }
                }
                Text("${filtered.size} books", color = Muted2, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (filtered.isEmpty()) item { RoyalEmpty(Icons.AutoMirrored.Filled.MenuBook, if (books.isEmpty()) "No books yet. Tap Add." else "No books match") }
        items(filtered, key = { it.optString("id") }) { book -> BookRow(book, onEdit = { editing = book }, onPrice = { pricing = book }) }
    }

    if (creating) BookDialog(null, onDismiss = { creating = false }) { title, language, sku, isbn, paise ->
        run {
            val body = JSONObject().put("title", title).put("language", language).put("sku", sku).put("pricePaise", paise ?: 0)
            if (isbn.isNotBlank()) body.put("isbn", isbn)
            request("/books", session.token, body)
            session.message = "Book created: $title"
            creating = false
            refreshAll()
        }
    }
    editing?.let { b ->
        BookDialog(b, onDismiss = { editing = null }) { title, language, sku, isbn, _ ->
            run {
                submit("/books/update", JSONObject().put("requestId", UUID.randomUUID().toString()).put("bookId", b.optString("id"))
                    .put("title", title).put("language", language).put("sku", sku).put("isbn", isbn.ifBlank { JSONObject.NULL }))
                session.message = "Book updated"
                editing = null
                refreshAll()
            }
        }
    }
    pricing?.let { b ->
        PriceDialog(b, onDismiss = { pricing = null }) { paise, from ->
            run {
                submit("/books/price", JSONObject().put("requestId", UUID.randomUUID().toString()).put("bookId", b.optString("id"))
                    .put("pricePaise", paise).put("effectiveFrom", from))
                session.message = "Price ${formatRupees(paise)} for ${b.optString("title")} from ${prettyDate(from)}"
                pricing = null
                refreshAll()
            }
        }
    }
}

@Composable
private fun BookRow(book: JSONObject, onEdit: () -> Unit, onPrice: () -> Unit) {
    val price = bookPrice(book)
    RoyalCard(onClick = onEdit, padding = 12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookTile(book.optString("title"), book.optString("language"), 46.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(book.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${book.optString("language")} • ${book.optString("sku")}" + book.optString("isbn").takeIf { it.isNotBlank() && it != "null" }?.let { " • $it" }.orEmpty(),
                    color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoyalTag("Godown ${book.optInt("godown_qty")}", if (book.optInt("godown_qty") > 0) Navy else Muted2)
                    RoyalTag("Stalls ${book.optInt("stall_qty")}", if (book.optInt("stall_qty") > 0) Success else Muted2)
                }
            }
            Surface(
                shape = RoundedCornerShape(14.dp), color = if (price > 0) Color(0xFFFFF3DC) else Danger.copy(alpha = 0.1f),
                modifier = Modifier.bouncyClick(onClick = onPrice)
            ) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (price > 0) formatRupees(price) else "No price", color = if (price > 0) Navy else Danger, fontWeight = FontWeight.Bold)
                    Text("Set price", color = Saffron, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun BookDialog(book: JSONObject?, onDismiss: () -> Unit, onSave: (String, String, String, String, Int?) -> Unit) {
    var title by remember { mutableStateOf(book?.optString("title").orEmpty()) }
    var language by remember { mutableStateOf(book?.optString("language").orEmpty()) }
    var sku by remember { mutableStateOf(book?.optString("sku").orEmpty()) }
    var isbn by remember { mutableStateOf(book?.optString("isbn")?.takeIf { it != "null" }.orEmpty()) }
    var price by remember { mutableStateOf("") }
    val valid = title.isNotBlank() && language.isNotBlank() && sku.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(if (book == null) Icons.Filled.Add else Icons.Filled.Edit, contentDescription = null, tint = Saffron) },
        title = { Text(if (book == null) "Add a book" else "Edit book", color = Navy) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RoyalField(title, { title = it }, "Title")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoyalField(language, { language = it }, "Language", Modifier.weight(1f))
                    RoyalField(sku, { sku = it }, "SKU", Modifier.weight(1f))
                }
                RoyalField(isbn, { isbn = it }, "ISBN (optional)")
                if (book == null) RoyalField(price, { v -> price = v.filter { it.isDigit() || it == '.' } }, "Price ₹ (optional)", keyboard = KeyboardType.Decimal)
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(title.trim(), language.trim(), sku.trim(), isbn.trim(), rupeesToPaise(price)) }) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted2) } }
    )
}

@Composable
private fun PriceDialog(book: JSONObject, onDismiss: () -> Unit, onSave: (Int, String) -> Unit) {
    val current = bookPrice(book)
    val today = remember { todayIst() }
    var rupees by remember { mutableStateOf(if (current > 0) (current / 100.0).toString().removeSuffix(".0") else "") }
    var from by remember { mutableStateOf(today.toString()) }
    val paise = rupeesToPaise(rupees)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.CurrencyRupee, contentDescription = null, tint = Saffron) },
        title = { Text(book.optString("title"), color = Navy, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Current price: " + if (current > 0) formatRupees(current) else "none", color = Muted2)
                RoyalField(rupees, { v -> rupees = v.filter { it.isDigit() || it == '.' } }, "New price (₹)", keyboard = KeyboardType.Decimal)
                RoyalDateField("Effective from", from, { from = it }, Modifier.fillMaxWidth(), minDate = today)
                if (LocalDate.parse(from).isAfter(today)) Muted("Sellers keep the current price until ${prettyDate(from)}.")
            }
        },
        confirmButton = {
            TextButton(enabled = paise != null && paise >= 1, onClick = { onSave(paise!!, from) }) { Text("Save price", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted2) } }
    )
}
