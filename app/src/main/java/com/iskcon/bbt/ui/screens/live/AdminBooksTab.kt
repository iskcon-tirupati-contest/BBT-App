package com.iskcon.bbt.ui.screens.live

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

private enum class BookFilter(val label: String) {
    All("All"), Unpriced("No price"), NoCode("No barcode"), Godown("In godown"), Empty("Out of stock"), Off("Switched off")
}

private fun bookPrice(book: JSONObject): Int = when {
    book.has("effective_price_paise") -> book.optInt("effective_price_paise")
    book.has("book_price_paise") -> book.optInt("book_price_paise")
    else -> book.optInt("price_paise")
}

/** Upper-case letters and digits only, the same rule the server uses for barcodes. */
private fun normBarcode(s: String) = s.uppercase().filter { it.isLetterOrDigit() }

/** A submitted search that looks like a scan: no spaces and at least one digit. */
private fun looksLikeBarcode(s: String) = s.isNotBlank() && !s.trim().contains(' ') && s.any { it.isDigit() } && normBarcode(s).length >= 4

private fun isbnOf(book: JSONObject) = book.optString("isbn").takeIf { it != "null" }.orEmpty()

/** Linked barcodes plus the catalogue ISBN, normalised. */
private fun codesOf(book: JSONObject): List<String> {
    val arr = book.optJSONArray("barcodes") ?: JSONArray()
    val linked = (0 until arr.length()).map { normBarcode(arr.optString(it)) }.filter { it.isNotEmpty() }
    val isbn = normBarcode(isbnOf(book))
    return if (isbn.isNotEmpty() && isbn !in linked) linked + isbn else linked
}

private fun hasCode(book: JSONObject) = (book.optJSONArray("barcodes")?.length() ?: 0) > 0 || isbnOf(book).isNotBlank()

private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

/**
 * Books (admin): one place for every title. List with search-or-scan, a page per book (details, price, barcodes, stock),
 * a fast barcode mode for linking many books in a row, and a paste-list import.
 */
@Composable
fun AdminBooksTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    @Suppress("UNUSED_PARAMETER") refreshAll: suspend () -> Unit
) {
    var openBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var fastMode by rememberSaveable { mutableStateOf(false) }
    // Kept here so the list comes back with the same search and chip after a book page closes.
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(BookFilter.All) }

    suspend fun refreshBooks() { session.books = rows(request("/books", session.token)) }

    when {
        fastMode -> FastBarcodeMode(session, run, submit, onExit = { fastMode = false; run { refreshBooks() } })
        openBookId != null -> BookPage(
            bookId = openBookId!!, session = session, run = run, submit = submit,
            onClose = { openBookId = null }, refreshBooks = { refreshBooks() }
        )
        else -> BooksList(
            session, run, submit, search = search, onSearch = { search = it }, filter = filter, onFilter = { filter = it },
            refreshBooks = { refreshBooks() }, onOpen = { openBookId = it }, onFastMode = { fastMode = true }
        )
    }
}

// ---------- List ----------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BooksList(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    search: String,
    onSearch: (String) -> Unit,
    filter: BookFilter,
    onFilter: (BookFilter) -> Unit,
    refreshBooks: suspend () -> Unit,
    onOpen: (String) -> Unit,
    onFastMode: () -> Unit
) {
    var unknownCode by rememberSaveable { mutableStateOf<String?>(null) }
    var inactive by remember { mutableStateOf<List<JSONObject>?>(null) }
    var creating by remember { mutableStateOf(false) }
    var pasting by remember { mutableStateOf(false) }

    LaunchedEffect(filter) {
        if (filter == BookFilter.Off && inactive == null) run { inactive = rows(request("/books/inactive", session.token)) }
    }

    val books = session.books
    val source = if (filter == BookFilter.Off) inactive.orEmpty() else books
    val filtered = remember(source, search, filter) {
        val q = search.trim()
        source.filter { b ->
            (q.isEmpty() || listOf("title", "language", "sku", "isbn").any { b.optString(it).contains(q, ignoreCase = true) } ||
                (looksLikeBarcode(q) && codesOf(b).any { it.contains(normBarcode(q)) })) &&
                when (filter) {
                    BookFilter.All, BookFilter.Off -> true
                    BookFilter.Unpriced -> bookPrice(b) <= 0
                    BookFilter.NoCode -> !hasCode(b)
                    BookFilter.Godown -> b.optInt("godown_qty") > 0
                    BookFilter.Empty -> b.optInt("godown_qty") + b.optInt("stall_qty") <= 0
                }
        }
    }
    val unpriced = remember(books) { books.count { bookPrice(it) <= 0 } }
    val withCode = remember(books) { books.count { hasCode(it) } }

    fun onSearchSubmit(raw: String) {
        val text = raw.trim()
        if (!looksLikeBarcode(text)) { onSearch(text); return }
        val code = normBarcode(text)
        onSearch("")
        unknownCode = null
        val local = (books + inactive.orEmpty()).firstOrNull { code in codesOf(it) }
        if (local != null) { onOpen(local.optString("id")); return }
        run {
            try {
                val hit = JSONObject(request("/barcodes/$code", session.token))
                onOpen(hit.optString("book_id"))
            } catch (e: ApiError) {
                if (e.status != 404) throw e
                unknownCode = code
            }
        }
    }

    fun linkUnknown(book: JSONObject) {
        val code = unknownCode ?: return
        run {
            submit("/barcodes", JSONObject().put("requestId", newRequestId()).put("bookId", book.optString("id")).put("code", code))
            session.message = "Linked $code → ${book.optString("title")}"
            unknownCode = null
            refreshBooks()
        }
    }

    LazyColumn(Modifier.fillMaxSize().background(Ivory), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            RoyalHero(
                "Catalogue", "${books.size} titles",
                sub = if (unpriced > 0) "$unpriced without a price: sellers can't sell them" else "Every title has a price",
                figures = listOf(
                    "Godown units" to "%,d".format(books.sumOf { it.optInt("godown_qty") }),
                    "Stall units" to "%,d".format(books.sumOf { it.optInt("stall_qty") }),
                    "Barcodes" to "$withCode/${books.size}"
                )
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(Icons.Filled.QrCodeScanner, "Add barcodes", Navy, Modifier.weight(1f), onFastMode)
                PillButton(Icons.Filled.ContentPaste, "Paste list", Navy, Modifier.weight(1f)) { pasting = true }
            }
        }
        stickyHeader {
            Column(Modifier.fillMaxWidth().background(Ivory).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ScanInput(
                        value = search, onValueChange = onSearch, onSubmit = { onSearchSubmit(it) },
                        label = "Search or scan a barcode", onCameraError = { session.message = it },
                        modifier = Modifier.weight(1f), autofocus = false
                    )
                    Spacer(Modifier.width(8.dp))
                    PillButton(Icons.Filled.Add, "Add", Saffron) { creating = true }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BookFilter.values().forEach { f -> AdminChip(f.label, filter == f) { onFilter(f) } }
                }
                unknownCode?.let { code ->
                    Surface(shape = RoundedCornerShape(14.dp), color = Saffron.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("New barcode $code: tap the book it belongs to", color = Navy, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            TextButton(onClick = { unknownCode = null }) { Text("Cancel", color = Muted2) }
                        }
                    }
                }
                Text("${filtered.size} books", color = Muted2, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (filtered.isEmpty()) item {
            RoyalEmpty(
                Icons.AutoMirrored.Filled.MenuBook,
                when {
                    filter == BookFilter.Off && inactive == null -> "Loading…"
                    filter == BookFilter.Off -> "No switched-off books"
                    books.isEmpty() -> "No books yet. Tap Add."
                    else -> "No books match"
                }
            )
        }
        items(filtered, key = { it.optString("id") }) { book ->
            BookRow(book, linking = unknownCode != null && filter != BookFilter.Off) {
                if (unknownCode != null && filter != BookFilter.Off) linkUnknown(book) else onOpen(book.optString("id"))
            }
        }
    }

    if (creating) BookDialog(null, onDismiss = { creating = false }) { title, language, sku, isbn, paise, barcode ->
        run {
            val body = JSONObject().put("requestId", newRequestId()).put("title", title).put("language", language).put("sku", sku)
            if (isbn.isNotBlank()) body.put("isbn", isbn)
            if (paise != null && paise > 0) body.put("pricePaise", paise)
            if (barcode.isNotBlank()) body.put("barcode", barcode)
            submit("/books/create", body)
            session.message = "Book created: $title"
            creating = false
            refreshBooks()
        }
    }
    if (pasting) PasteBarcodesDialog(session, run, submit, refreshBooks, onDismiss = { pasting = false })
}

@Composable
private fun PillButton(icon: ImageVector, text: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(50), color = color, shadowElevation = 3.dp, modifier = modifier.bouncyClick(onClick = onClick)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Text(" $text", color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun BookRow(book: JSONObject, linking: Boolean, onClick: () -> Unit) {
    val price = bookPrice(book)
    RoyalCard(onClick = onClick, padding = 12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookTile(book.optString("title"), book.optString("language"), 46.dp, dimmed = !book.optBoolean("active", true))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(book.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${book.optString("language")} • ${book.optString("sku")}", color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoyalTag("Godown ${book.optInt("godown_qty")}", if (book.optInt("godown_qty") > 0) Navy else Muted2)
                    RoyalTag("Stalls ${book.optInt("stall_qty")}", if (book.optInt("stall_qty") > 0) Success else Muted2)
                    if (hasCode(book)) RoyalTag("Barcode", Success) else RoyalTag("No barcode", Danger)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (linking) RoyalTag("Link here", Saffron, solid = true)
                else Text(if (price > 0) formatRupees(price) else "No price", color = if (price > 0) Navy else Danger, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PasteBarcodesDialog(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshBooks: suspend () -> Unit,
    onDismiss: () -> Unit
) {
    var paste by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<JSONObject?>(null) }
    val rows = parsePasted(paste, "sku").filter { it.size >= 2 && it[0].isNotBlank() && it[1].isNotBlank() }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.ContentPaste, contentDescription = null, tint = Saffron) },
        title = { Text("Paste barcodes", color = Navy) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Muted("Two columns from a spreadsheet: SKU, barcode. One book per line.")
                OutlinedTextField(paste, { paste = it; result = null }, label = { Text("SKU, barcode") }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp))
                result?.let { r ->
                    Text("Linked ${r.optInt("linked")} • already linked ${r.optInt("already")} • skipped ${r.optJSONArray("skipped")?.length() ?: 0}", color = Success, fontWeight = FontWeight.SemiBold)
                    r.optJSONArray("skipped").objects().take(50).forEach { s ->
                        Muted("Line ${s.optInt("line")}: ${s.optString("sku")} ${s.optString("code")} → ${s.optString("reason")}")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = rows.isNotEmpty() && !session.busy && session.pending.isEmpty(), onClick = {
                val arr = JSONArray().also { a -> rows.forEach { a.put(JSONObject().put("sku", it[0]).put("code", it[1])) } }
                run {
                    result = submit("/barcodes/import", JSONObject().put("requestId", newRequestId()).put("rows", arr))
                    paste = ""
                    refreshBooks()
                }
            }) { Text("Import ${rows.size}", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close", color = Muted2) } }
    )
}

// ---------- Book page ----------

@Composable
private fun BookPage(
    bookId: String,
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    onClose: () -> Unit,
    refreshBooks: suspend () -> Unit
) {
    BackHandler(onBack = onClose)
    var detail by remember(bookId) { mutableStateOf<JSONObject?>(null) }
    var editing by remember { mutableStateOf(false) }
    var pricing by remember { mutableStateOf(false) }
    var confirmActive by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    var scan by remember { mutableStateOf("") }

    LaunchedEffect(bookId) { run { detail = JSONObject(request("/books/$bookId/detail", session.token)) } }

    suspend fun changed() {
        detail = JSONObject(request("/books/$bookId/detail", session.token))
        refreshBooks()
    }

    fun addBarcode(raw: String) {
        val code = normBarcode(raw)
        scan = ""
        if (code.length < 4) { session.message = "Too short for a barcode"; return }
        run {
            submit("/barcodes", JSONObject().put("requestId", newRequestId()).put("bookId", bookId).put("code", code))
            session.message = "Barcode $code added"
            changed()
        }
    }

    val d = detail
    Column(Modifier.fillMaxSize().background(Ivory).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to books", tint = Navy) }
            Text("All books", color = Navy, fontWeight = FontWeight.SemiBold)
        }
        if (d == null) RoyalEmpty(Icons.AutoMirrored.Filled.MenuBook, "Loading…") else BookPageCards(d, session, onEdit = { editing = true },
            onToggle = { confirmActive = true }, onPrice = { pricing = true }, onRemove = { removing = it }, scan = scan, onScan = { scan = it }, onAdd = { addBarcode(it) })
    }

    val book = d?.optJSONObject("book") ?: return
    if (editing) BookDialog(book, onDismiss = { editing = false }) { title, language, sku, isbn, _, _ ->
        run {
            submit("/books/update", JSONObject().put("requestId", newRequestId()).put("bookId", bookId)
                .put("title", title).put("language", language).put("sku", sku).put("isbn", isbn.ifBlank { JSONObject.NULL }))
            session.message = "Book updated"
            editing = false
            changed()
        }
    }
    if (pricing) PriceDialog(book, onDismiss = { pricing = false }) { paise, from ->
        run {
            submit("/books/price", JSONObject().put("requestId", newRequestId()).put("bookId", bookId).put("pricePaise", paise).put("effectiveFrom", from))
            session.message = "Price ${formatRupees(paise)} for ${book.optString("title")} from ${prettyDate(from)}"
            pricing = false
            changed()
        }
    }
    if (confirmActive) {
        val active = book.optBoolean("active", true)
        AlertDialog(
            onDismissRequest = { confirmActive = false },
            title = { Text(if (active) "Switch off this book?" else "Switch this book back on?", color = Navy) },
            text = {
                Text(
                    if (active) "${book.optString("title")} will disappear from selling and stock pages. Its history stays. You can switch it back on under Switched off."
                    else "${book.optString("title")} will appear again for selling and stock.",
                    color = Muted2
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    run {
                        submit("/books/update", JSONObject().put("requestId", newRequestId()).put("bookId", bookId).put("active", !active))
                        session.message = if (active) "Switched off" else "Switched on"
                        confirmActive = false
                        changed()
                    }
                }) { Text(if (active) "Switch off" else "Switch on", color = if (active) Danger else Success, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { confirmActive = false }) { Text("Cancel", color = Muted2) } }
        )
    }
    removing?.let { code ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove barcode $code?", color = Navy) },
            text = { Text("Scanning $code will no longer find this book.", color = Muted2) },
            confirmButton = {
                TextButton(onClick = {
                    run {
                        submit("/barcodes/unlink", JSONObject().put("requestId", newRequestId()).put("code", code))
                        session.message = "Barcode $code removed"
                        removing = null
                        changed()
                    }
                }) { Text("Remove", color = Danger, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel", color = Muted2) } }
        )
    }
}

/** The four cards of a book page: details, price, barcodes, stock. */
@Composable
private fun BookPageCards(
    d: JSONObject,
    session: LiveSession,
    onEdit: () -> Unit,
    onToggle: () -> Unit,
    onPrice: () -> Unit,
    onRemove: (String) -> Unit,
    scan: String,
    onScan: (String) -> Unit,
    onAdd: (String) -> Unit
) {
    val book = d.getJSONObject("book")
    val active = book.optBoolean("active", true)

    // Details
    RoyalCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookTile(book.optString("title"), book.optString("language"), 56.dp, dimmed = !active)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(book.optString("title"), color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                if (!active) RoyalTag("Switched off", Danger)
            }
        }
        Spacer(Modifier.height(8.dp))
        KeyValue("Language", book.optString("language"))
        KeyValue("SKU", book.optString("sku"))
        KeyValue("ISBN", isbnOf(book).ifBlank { "—" })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onEdit) { Text("Edit details", color = Saffron, fontWeight = FontWeight.Bold) }
            TextButton(onClick = onToggle) {
                Text(if (active) "Switch off" else "Switch on", color = if (active) Danger else Success, fontWeight = FontWeight.Bold)
            }
        }
    }

    // Price
    SectionTitle("Price")
    RoyalCard {
        val price = bookPrice(book)
        KeyValue("Current", if (price > 0) formatRupees(price) else "No price", valueColor = if (price > 0) Navy else Danger, bold = true)
        val prices = d.optJSONArray("prices").objects()
        prices.filter { it.optBoolean("upcoming") }.forEach { p ->
            KeyValue("From ${prettyDate(p.optString("effective_from"))}", formatRupees(p.optInt("price_paise")), valueColor = Saffron)
        }
        val history = prices.filterNot { it.optBoolean("upcoming") }
        if (history.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Muted("History")
            history.forEach { p -> KeyValue(prettyDate(p.optString("effective_from")), formatRupees(p.optInt("price_paise"))) }
        }
        TextButton(enabled = active, onClick = onPrice) { Text("Change price", color = Saffron, fontWeight = FontWeight.Bold) }
    }

    // Barcodes
    SectionTitle("Barcodes")
    RoyalCard {
        val codes = d.optJSONArray("barcodes").objects()
        if (codes.isEmpty()) Text("No barcode yet: sellers can't scan this book", color = Danger)
        codes.forEach { c ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.optString("code"), color = Navy, fontWeight = FontWeight.SemiBold)
                    Muted(
                        if (!c.optBoolean("removable")) "Catalogue ISBN"
                        else listOfNotNull(
                            c.optString("added_by").takeIf { it.isNotBlank() && it != "null" }?.let { "by $it" },
                            c.optString("created_at").takeIf { it.isNotBlank() && it != "null" }?.let { prettyDate(it) }
                        ).joinToString(" • ")
                    )
                }
                if (c.optBoolean("removable")) TextButton(onClick = { onRemove(c.optString("code")) }) { Text("Remove", color = Danger) }
            }
        }
        if (active) {
            Spacer(Modifier.height(6.dp))
            ScanInput(scan, onScan, onAdd, "Scan or type a barcode", onCameraError = { session.message = it }, modifier = Modifier.fillMaxWidth(), autofocus = false)
        }
    }

    // Stock
    SectionTitle("Stock")
    RoyalCard {
        val stock = d.optJSONArray("stock").objects()
        if (stock.isEmpty()) Muted("No stock anywhere")
        stock.forEach { s -> KeyValue(s.optString("name") + if (s.optString("kind") == "godown") " (godown)" else "", "%,d".format(s.optInt("quantity"))) }
        if (stock.isNotEmpty()) KeyValue("Total", "%,d".format(stock.sumOf { it.optInt("quantity") }), bold = true)
    }
}

// ---------- Fast barcode mode ----------

@Composable
private fun FastBarcodeMode(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    onExit: () -> Unit
) {
    BackHandler(onBack = onExit)
    val context = LocalContext.current
    var inStockOnly by rememberSaveable { mutableStateOf(true) }
    var autoCamera by rememberSaveable { mutableStateOf(false) }
    var index by rememberSaveable { mutableStateOf(0) }
    var linked by rememberSaveable { mutableStateOf(0) }
    var scan by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    // Taken once when the mode opens (books are not refreshed until it closes); only the stock toggle rebuilds it.
    val all = remember { session.books }
    val queue = remember(inStockOnly) {
        all.filter { it.optBoolean("active", true) && !hasCode(it) && (!inStockOnly || it.optInt("godown_qty") + it.optInt("stall_qty") > 0) }
            .sortedWith(
                compareByDescending<JSONObject> { it.optInt("godown_qty") }
                    .thenByDescending { it.optInt("stall_qty") }
                    .thenBy { it.optString("title").lowercase() }
            )
    }
    val current = queue.getOrNull(index)

    fun link(raw: String) {
        val book = current ?: return
        val code = normBarcode(raw)
        scan = ""
        if (code.length < 4) { note = false to "Too short for a barcode"; return }
        run {
            try {
                submit("/barcodes", JSONObject().put("requestId", newRequestId()).put("bookId", book.optString("id")).put("code", code))
                linked++
                note = true to "Linked $code → ${book.optString("title")}"
                index++
            } catch (e: ApiError) {
                if (e.status != 409) throw e
                note = false to (e.message ?: "Barcode already linked to another book")
            }
        }
    }

    fun openCamera() {
        GmsBarcodeScanning.getClient(context).startScan()
            .addOnSuccessListener { b -> b.rawValue?.let { link(it) } }
            .addOnCanceledListener { autoCamera = false }
            .addOnFailureListener { note = false to "Camera scan unavailable: ${it.message}" }
    }

    // Give the reader ~1.5 s to see the title, then open the camera for the next book.
    LaunchedEffect(current?.optString("id"), autoCamera) {
        if (autoCamera && current != null) {
            delay(1500)
            if (!session.busy) openCamera()
        }
    }

    Column(Modifier.fillMaxSize().background(Ivory).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onExit) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Done", tint = Navy) }
            Text("Add barcodes", color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onExit) { Text("Done", color = Saffron, fontWeight = FontWeight.Bold) }
        }
        Text("Linked $linked · ${(queue.size - index).coerceAtLeast(0)} left", color = Navy, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Only books in stock", color = Navy, modifier = Modifier.weight(1f))
            Switch(checked = inStockOnly, onCheckedChange = { inStockOnly = it; index = 0 })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Open camera automatically", color = Navy, modifier = Modifier.weight(1f))
            Switch(checked = autoCamera, onCheckedChange = { autoCamera = it })
        }

        if (current == null) {
            RoyalCard {
                Text(if (queue.isEmpty()) "Every book here already has a barcode" else "All done", color = Success, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Muted("Linked $linked barcodes in this round.")
                TextButton(onClick = onExit) { Text("Back to books", color = Saffron, fontWeight = FontWeight.Bold) }
            }
        } else FastBookCard(current, scan, onScan = { scan = it }, onLink = { link(it) }, onCamera = { openCamera() },
            onSkip = { note = null; index++ }, busy = session.busy, note = note, onCameraError = { note = false to it })
    }
}

@Composable
private fun FastBookCard(
    current: JSONObject,
    scan: String,
    onScan: (String) -> Unit,
    onLink: (String) -> Unit,
    onCamera: () -> Unit,
    onSkip: () -> Unit,
    busy: Boolean,
    note: Pair<Boolean, String>?,
    onCameraError: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RoyalCard(padding = 20) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                BookTile(current.optString("title"), current.optString("language"), 72.dp)
                Spacer(Modifier.height(10.dp))
                Text(current.optString("title"), color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
                Text("${current.optString("language")} • ${current.optString("sku")}", color = Muted2)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoyalTag("Godown ${current.optInt("godown_qty")}", Navy)
                    RoyalTag("Stalls ${current.optInt("stall_qty")}", Success)
                }
            }
        }
        // Hardware scanners type into this field; the camera button and the Scan button both open the camera.
        ScanInput(scan, onScan, onLink, "Scan this book's barcode", onCameraError = onCameraError,
            modifier = Modifier.fillMaxWidth(), onCamera = onCamera, autofocus = true)
        note?.let { (good, text) -> Text(text, color = if (good) Success else Danger, fontWeight = FontWeight.SemiBold) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(Icons.Filled.QrCodeScanner, "Scan", Saffron, Modifier.weight(1f)) { if (!busy) onCamera() }
            PillButton(Icons.AutoMirrored.Filled.ArrowForward, "Skip", Muted2, Modifier.weight(1f), onSkip)
        }
    }
}

// ---------- Dialogs ----------

@Composable
private fun BookDialog(book: JSONObject?, onDismiss: () -> Unit, onSave: (String, String, String, String, Int?, String) -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(book?.optString("title").orEmpty()) }
    var language by remember { mutableStateOf(book?.optString("language").orEmpty()) }
    var sku by remember { mutableStateOf(book?.optString("sku").orEmpty()) }
    var isbn by remember { mutableStateOf(book?.let { isbnOf(it) }.orEmpty()) }
    var price by remember { mutableStateOf("") }
    var barcode by remember { mutableStateOf("") }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val valid = title.isNotBlank() && language.isNotBlank() && sku.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(if (book == null) Icons.Filled.Add else Icons.Filled.Edit, contentDescription = null, tint = Saffron) },
        title = { Text(if (book == null) "Add a book" else "Edit book", color = Navy) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RoyalField(title, { title = it }, "Title")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoyalField(language, { language = it }, "Language", Modifier.weight(1f))
                    RoyalField(sku, { sku = it }, "SKU", Modifier.weight(1f))
                }
                RoyalField(isbn, { isbn = it }, "ISBN (optional)")
                if (book == null) {
                    RoyalField(price, { v -> price = v.filter { it.isDigit() || it == '.' } }, "Price ₹ (optional)", keyboard = KeyboardType.Decimal)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RoyalField(barcode, { barcode = it }, "Barcode (optional)", Modifier.weight(1f))
                        IconButton(onClick = {
                            GmsBarcodeScanning.getClient(context).startScan()
                                .addOnSuccessListener { b -> b.rawValue?.let { barcode = normBarcode(it) } }
                                .addOnFailureListener { cameraError = "Camera scan unavailable: ${it.message}" }
                        }) { Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan barcode", tint = Navy) }
                    }
                    cameraError?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(title.trim(), language.trim(), sku.trim(), isbn.trim(), rupeesToPaise(price), normBarcode(barcode)) }) {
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
