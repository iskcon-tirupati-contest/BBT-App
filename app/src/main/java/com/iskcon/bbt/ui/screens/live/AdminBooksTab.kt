package com.iskcon.bbt.ui.screens.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

/** Which stock a row counts: everywhere, the godown, or the stalls. */
private enum class Place(val label: String) { All("All"), Godown("In godown"), Stalls("In stalls") }

private enum class StockFilter { Any, InStock, OutOfStock }

private fun bookPrice(book: JSONObject): Int = when {
    book.has("effective_price_paise") -> book.optInt("effective_price_paise")
    book.has("book_price_paise") -> book.optInt("book_price_paise")
    else -> book.optInt("price_paise")
}

private fun qtyIn(book: JSONObject, place: Place) = when (place) {
    Place.All -> book.optInt("godown_qty") + book.optInt("stall_qty")
    Place.Godown -> book.optInt("godown_qty")
    Place.Stalls -> book.optInt("stall_qty")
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

private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

/** Languages in the catalogue, those with the most godown stock first. */
private fun languagesOf(books: List<JSONObject>): List<String> =
    books.groupBy { it.optString("language").trim() }.filterKeys { it.isNotEmpty() }
        .entries.sortedWith(compareByDescending<Map.Entry<String, List<JSONObject>>> { e -> e.value.sumOf { it.optInt("godown_qty") } }.thenBy { it.key })
        .map { it.key }

/** The book code is internal: new titles get one automatically, in the same style as the imported catalogue. */
private fun newSku() = "BBT-" + UUID.randomUUID().toString().replace("-", "").take(20)

private fun paiseToRupeesText(p: Int) = if (p > 0) (p / 100.0).toString().removeSuffix(".0") else ""

/**
 * Books (admin): search or scan, filter by language, stock and place, tap a book to edit it.
 * The More chips above stay fixed; this screen only scrolls its own list.
 */
@Composable
fun AdminBooksTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    @Suppress("UNUSED_PARAMETER") refreshAll: suspend () -> Unit
) {
    var openBookId by rememberSaveable { mutableStateOf<String?>(null) }
    // Kept here so the list comes back with the same search and filters after a book page closes.
    var search by rememberSaveable { mutableStateOf("") }
    var language by rememberSaveable { mutableStateOf<String?>(null) }
    var stock by rememberSaveable { mutableStateOf(StockFilter.Any) }
    var notSelling by rememberSaveable { mutableStateOf(false) }
    var place by rememberSaveable { mutableStateOf(Place.All) }

    suspend fun refreshBooks() { session.books = rows(request("/books", session.token)) }

    val id = openBookId
    if (id != null) {
        BookPage(bookId = id, session = session, run = run, submit = submit, onClose = { openBookId = null }, refreshBooks = { refreshBooks() })
    } else {
        BooksList(
            session, run, submit,
            search = search, onSearch = { search = it },
            language = language, onLanguage = { language = it },
            stock = stock, onStock = { stock = it },
            notSelling = notSelling, onNotSelling = { notSelling = it },
            place = place, onPlace = { place = it },
            refreshBooks = { refreshBooks() }, onOpen = { openBookId = it }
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
    search: String, onSearch: (String) -> Unit,
    language: String?, onLanguage: (String?) -> Unit,
    stock: StockFilter, onStock: (StockFilter) -> Unit,
    notSelling: Boolean, onNotSelling: (Boolean) -> Unit,
    place: Place, onPlace: (Place) -> Unit,
    refreshBooks: suspend () -> Unit,
    onOpen: (String) -> Unit
) {
    var unknownCode by rememberSaveable { mutableStateOf<String?>(null) }
    var inactive by remember { mutableStateOf<List<JSONObject>?>(null) }
    var creating by remember { mutableStateOf(false) }

    LaunchedEffect(notSelling) {
        if (notSelling && inactive == null) run { inactive = rows(request("/books/inactive", session.token)) }
    }

    val books = session.books
    val languages = remember(books) { languagesOf(books) }
    val source = if (notSelling) inactive.orEmpty() else books
    val filtered = remember(source, search, language, stock, place) {
        val q = search.trim()
        source.filter { b ->
            val qty = qtyIn(b, place)
            (q.isEmpty() || b.optString("title").contains(q, ignoreCase = true) || b.optString("language").contains(q, ignoreCase = true) ||
                (looksLikeBarcode(q) && codesOf(b).any { it.contains(normBarcode(q)) })) &&
                (language == null || b.optString("language").trim().equals(language, ignoreCase = true)) &&
                when (stock) {
                    StockFilter.Any -> place == Place.All || qty > 0
                    StockFilter.InStock -> qty > 0
                    StockFilter.OutOfStock -> qty <= 0
                }
        }
    }
    val unpriced = remember(books) { books.count { bookPrice(it) <= 0 } }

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
                onOpen(JSONObject(request("/barcodes/$code", session.token)).optString("book_id"))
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
            session.message = "Barcode $code linked to ${book.optString("title")}"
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
                    "Languages" to languages.size.toString()
                )
            )
        }
        stickyHeader {
            Column(Modifier.fillMaxWidth().background(Ivory).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ScanInput(
                        value = search, onValueChange = onSearch, onSubmit = { onSearchSubmit(it) },
                        label = "Search books or scan", onCameraError = { session.message = it },
                        modifier = Modifier.weight(1f), autofocus = false
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(shape = RoundedCornerShape(50), color = Saffron, shadowElevation = 3.dp, modifier = Modifier.bouncyClick { creating = true }) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Text(" Add", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LanguageChip(language, languages, onLanguage)
                    AdminChip("In stock", stock == StockFilter.InStock) { onStock(if (stock == StockFilter.InStock) StockFilter.Any else StockFilter.InStock) }
                    AdminChip("Out of stock", stock == StockFilter.OutOfStock) { onStock(if (stock == StockFilter.OutOfStock) StockFilter.Any else StockFilter.OutOfStock) }
                    AdminChip("Not selling", notSelling) { onNotSelling(!notSelling) }
                }
                PlaceTabs(place, onPlace)
                unknownCode?.let { code ->
                    Surface(shape = RoundedCornerShape(14.dp), color = Saffron.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("New barcode $code: tap the book it belongs to", color = Navy, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            TextButton(onClick = { unknownCode = null }) { Text("Cancel", color = Muted2) }
                        }
                    }
                }
                Text("${filtered.size} books" + if (notSelling) " not selling" else "", color = Muted2, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (filtered.isEmpty()) item {
            RoyalEmpty(
                Icons.AutoMirrored.Filled.MenuBook,
                when {
                    notSelling && inactive == null -> "Loading…"
                    notSelling -> "Every book is on sale"
                    books.isEmpty() -> "No books yet. Tap Add."
                    else -> "No books match"
                }
            )
        }
        items(filtered, key = { it.optString("id") }) { book ->
            val linking = unknownCode != null && !notSelling
            BookRow(book, qtyIn(book, place), linking) { if (linking) linkUnknown(book) else onOpen(book.optString("id")) }
        }
    }

    if (creating) AddBookDialog(languages, onDismiss = { creating = false }) { title, lang, paise, barcode ->
        run {
            val body = JSONObject().put("requestId", newRequestId()).put("title", title).put("language", lang).put("sku", newSku())
            if (paise != null && paise > 0) body.put("pricePaise", paise)
            if (barcode.isNotBlank()) body.put("barcode", barcode)
            val r = submit("/books/create", body)
            session.message = "Book added: $title"
            creating = false
            refreshBooks()
            r.optJSONObject("book")?.optString("id")?.takeIf { it.isNotBlank() }?.let(onOpen)
        }
    }
}

/** Chip that opens a menu of languages. */
@Composable
private fun LanguageChip(selected: String?, languages: List<String>, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            Modifier.bouncyClick { open = true }, shape = RoundedCornerShape(50),
            color = if (selected != null) Navy else Color.White,
            border = if (selected != null) null else BorderStroke(0.8.dp, Gold.copy(alpha = 0.5f))
        ) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(selected ?: "All languages", color = if (selected != null) GoldSoft else Navy, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = if (selected != null) GoldSoft else Navy)
            }
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("All languages", fontWeight = FontWeight.SemiBold) }, onClick = { onSelect(null); open = false })
            languages.forEach { l -> DropdownMenuItem(text = { Text(l, color = if (l == selected) Saffron else Navy) }, onClick = { onSelect(l); open = false }) }
        }
    }
}

/** All / In godown / In stalls as one segmented royal control. */
@Composable
private fun PlaceTabs(selected: Place, onSelect: (Place) -> Unit) {
    Surface(shape = RoundedCornerShape(50), color = Color.White, border = BorderStroke(0.8.dp, Gold.copy(alpha = 0.5f)), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(4.dp)) {
            Place.values().forEach { p ->
                val sel = p == selected
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (sel) Navy else Color.Transparent)
                        .bouncyClick { onSelect(p) }.padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) { Text(p.label, color = if (sel) GoldSoft else Navy, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge) }
            }
        }
    }
}

@Composable
private fun BookRow(book: JSONObject, qty: Int, linking: Boolean, onClick: () -> Unit) {
    val price = bookPrice(book)
    val inStock = qty > 0
    RoyalCard(onClick = onClick, padding = 12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookTile(book.optString("title"), book.optString("language"), 46.dp, dimmed = !book.optBoolean("active", true))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(book.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(book.optString("language"), color = Muted2, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            if (linking) RoyalTag("Link here", Saffron, solid = true)
            else {
                Text(if (price > 0) formatRupees(price) else "No price", color = if (price > 0) Navy else Danger, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Icon(
                    if (inStock) Icons.Filled.CheckCircle else Icons.Filled.Cancel,
                    contentDescription = if (inStock) "In stock" else "Out of stock",
                    tint = if (inStock) Success else Danger.copy(alpha = 0.75f), modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

// ---------- Book page ----------

/** A larger cloth-bound cover: initials, the full title and the language, in the book's colour. */
@Composable
private fun BookCover(title: String, language: String, height: Dp, dimmed: Boolean) {
    val palette = listOf(
        Color(0xFF13294B) to Color(0xFF2B4C80), Color(0xFF6B1E2A) to Color(0xFF9A3442), Color(0xFF7A4A0E) to Color(0xFFB0741F),
        Color(0xFF1E4D3A) to Color(0xFF2F7556), Color(0xFF4A2463) to Color(0xFF6E3B8F), Color(0xFF8A3B12) to Color(0xFFC0612A)
    )
    val (dark, light) = if (dimmed) Color(0xFF8D8D8D) to Color(0xFFB5B5B5) else palette[(title.hashCode() and 0x7fffffff) % palette.size]
    val initials = title.split(' ', '-').filter { it.isNotBlank() && it.first().isLetter() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "B" }
    Box(
        Modifier.size(width = height * 0.72f, height = height)
            .clip(RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp, topStart = 3.dp, bottomStart = 3.dp))
            .background(Brush.linearGradient(listOf(light, dark)))
    ) {
        Box(Modifier.align(Alignment.CenterStart).width(6.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.25f)))
        Box(Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp).fillMaxSize().border(1.dp, Gold.copy(alpha = if (dimmed) 0.3f else 0.9f), RoundedCornerShape(4.dp)))
        Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
            Text(initials, color = GoldSoft, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
            Text(title, color = Color.White, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Serif, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Text(language.uppercase(), color = GoldSoft, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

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
    LaunchedEffect(bookId) { run { detail = JSONObject(request("/books/$bookId/detail", session.token)) } }

    suspend fun changed() {
        detail = JSONObject(request("/books/$bookId/detail", session.token))
        refreshBooks()
    }

    val d = detail
    if (d == null) {
        Column(Modifier.fillMaxSize().background(Ivory).padding(14.dp)) {
            BackRow(onClose)
            RoyalEmpty(Icons.AutoMirrored.Filled.MenuBook, "Loading…")
        }
    } else {
        BookEditor(d, bookId, session, run, submit, onClose, changed = { changed() })
    }
}

@Composable
private fun BackRow(onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(Navy.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to books", tint = Navy, modifier = Modifier.size(20.dp))
            }
        }
        Text("All books", color = Navy, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BookEditor(
    d: JSONObject,
    bookId: String,
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    onClose: () -> Unit,
    changed: suspend () -> Unit
) {
    val book = d.getJSONObject("book")
    val active = book.optBoolean("active", true)
    val currentPrice = bookPrice(book)
    val today = remember { todayIst() }

    // Editable copy, reset whenever the server copy changes (after a save).
    var title by remember(d) { mutableStateOf(book.optString("title")) }
    var language by remember(d) { mutableStateOf(book.optString("language")) }
    var rupees by remember(d) { mutableStateOf(paiseToRupeesText(currentPrice)) }
    var priceFrom by remember(d) { mutableStateOf(today.toString()) }
    var scan by remember { mutableStateOf("") }
    var confirmOff by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    var showHistory by remember { mutableStateOf(false) }

    val paise = rupeesToPaise(rupees)
    val detailsChanged = title.trim() != book.optString("title") || language.trim() != book.optString("language")
    val priceChanged = paise != null && paise >= 1 && paise != currentPrice
    val valid = title.isNotBlank() && language.isNotBlank() && (rupees.isBlank() || (paise != null && paise >= 1))
    val dirty = detailsChanged || priceChanged

    val languages = remember(session.books) { languagesOf(session.books) }
    val stock = d.optJSONArray("stock").objects()
    val godown = stock.filter { it.optString("kind") == "godown" }.sumOf { it.optInt("quantity") }
    val stalls = stock.filter { it.optString("kind") != "godown" }.sumOf { it.optInt("quantity") }
    val prices = d.optJSONArray("prices").objects()
    val upcoming = prices.filter { it.optBoolean("upcoming") }

    fun save() = run {
        if (detailsChanged) {
            submit("/books/update", JSONObject().put("requestId", newRequestId()).put("bookId", bookId)
                .put("title", title.trim()).put("language", language.trim()))
        }
        if (priceChanged) {
            submit("/books/price", JSONObject().put("requestId", newRequestId()).put("bookId", bookId).put("pricePaise", paise).put("effectiveFrom", priceFrom))
        }
        session.message = if (priceChanged && LocalDate.parse(priceFrom).isAfter(today)) "Saved. New price ${formatRupees(paise!!)} from ${prettyDate(priceFrom)}" else "Saved"
        changed()
    }

    fun setActive(on: Boolean) = run {
        submit("/books/update", JSONObject().put("requestId", newRequestId()).put("bookId", bookId).put("active", on))
        session.message = if (on) "Back on sale" else "Not selling: hidden from sellers"
        changed()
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

    Column(Modifier.fillMaxSize().background(Ivory)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BackRow(onClose)

            // Cover hero
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(NavyDeep, Navy, Color(0xFF2B4C80))))
            ) {
                RotatingMandala(Modifier.size(200.dp).align(Alignment.TopEnd).padding(start = 60.dp), alpha = 0.10f)
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    BookCover(title.ifBlank { book.optString("title") }, language, 150.dp, dimmed = !active)
                    Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title.ifBlank { book.optString("title") }, color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        Text(language, color = GoldSoft, style = MaterialTheme.typography.bodyMedium)
                        Text(if (currentPrice > 0) formatRupees(currentPrice) else "No price yet", color = if (currentPrice > 0) Color.White else Saffron, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        RoyalTag(if (active) "On sale" else "Not selling", if (active) Success else Danger, solid = true)
                    }
                }
            }

            // Stock
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StockTile("Total", godown + stalls, Navy, Modifier.weight(1f))
                StockTile("In godown", godown, Saffron, Modifier.weight(1f))
                if (stalls > 0) StockTile("In stalls", stalls, Success, Modifier.weight(1f))
            }
            if (stock.size > 1) RoyalCard(padding = 12) {
                stock.forEach { s -> KeyValue(s.optString("name"), "%,d".format(s.optInt("quantity"))) }
            }

            // Details
            SectionTitle("Details")
            RoyalCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RoyalField(title, { title = it }, "Book name")
                    LanguagePicker(language, languages, onChange = { language = it })
                    RoyalField(rupees, { v -> rupees = v.filter { it.isDigit() || it == '.' } }, "Price (₹)", keyboard = KeyboardType.Decimal)
                    if (priceChanged) {
                        RoyalDateField("New price applies from", priceFrom, { priceFrom = it }, Modifier.fillMaxWidth(), minDate = today)
                        if (LocalDate.parse(priceFrom).isAfter(today) && currentPrice > 0) Muted("Sellers keep ${formatRupees(currentPrice)} until ${prettyDate(priceFrom)}.")
                    }
                    upcoming.forEach { p ->
                        Muted("Coming: ${formatRupees(p.optInt("price_paise"))} from ${prettyDate(p.optString("effective_from"))}")
                    }
                    if (prices.size > 1) {
                        TextButton(onClick = { showHistory = !showHistory }) { Text(if (showHistory) "Hide price history" else "Price history (${prices.size})", color = Saffron) }
                        if (showHistory) prices.forEach { p -> KeyValue(prettyDate(p.optString("effective_from")), formatRupees(p.optInt("price_paise"))) }
                    }
                }
            }

            // Selling
            RoyalCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (active) "On sale" else "Not selling", color = Navy, fontWeight = FontWeight.SemiBold)
                        Muted(if (active) "Sellers can find and sell this book." else "Hidden from sellers and stock pages. History is kept.")
                    }
                    Switch(
                        checked = active,
                        onCheckedChange = { on -> if (on) setActive(true) else confirmOff = true },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Success)
                    )
                }
            }

            // Barcodes
            SectionTitle("Barcodes")
            RoyalCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val codes = d.optJSONArray("barcodes").objects()
                    if (codes.isEmpty()) Text("No barcode yet: sellers can't scan this book", color = Danger, style = MaterialTheme.typography.bodySmall)
                    codes.forEach { c ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.QrCodeScanner, contentDescription = null, tint = Gold, modifier = Modifier.size(18.dp))
                            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                Text(c.optString("code"), color = Navy, fontWeight = FontWeight.SemiBold)
                                if (!c.optBoolean("removable")) Muted("ISBN")
                            }
                            if (c.optBoolean("removable")) TextButton(onClick = { removing = c.optString("code") }) { Text("Remove", color = Danger) }
                        }
                    }
                    if (active) ScanInput(scan, { scan = it }, { addBarcode(it) }, "Scan or type a barcode", onCameraError = { session.message = it }, modifier = Modifier.fillMaxWidth(), autofocus = false)
                }
            }
            Muted("Stock changes go through Inventory (receive, dispatch, counts) so every unit stays accounted for.")
            Spacer(Modifier.height(8.dp))
        }

        // Save bar appears only when something was changed.
        if (dirty) {
            Surface(color = Color.White, shadowElevation = 10.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        title = book.optString("title"); language = book.optString("language"); rupees = paiseToRupeesText(currentPrice); priceFrom = today.toString()
                    }) { Text("Undo", color = Muted2) }
                    Spacer(Modifier.weight(1f))
                    SaffronButton("Save changes", enabled = valid && !session.busy && session.pending.isEmpty(), onClick = { save() })
                }
            }
        }
    }

    if (confirmOff) AlertDialog(
        onDismissRequest = { confirmOff = false },
        title = { Text("Stop selling this book?", color = Navy) },
        text = { Text("${book.optString("title")} will be hidden from sellers and stock pages. Its history stays, and you can put it back on sale any time from Not selling.", color = Muted2) },
        confirmButton = { TextButton(onClick = { confirmOff = false; setActive(false) }) { Text("Stop selling", color = Danger, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { confirmOff = false }) { Text("Cancel", color = Muted2) } }
    )
    removing?.let { code ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove barcode $code?", color = Navy) },
            text = { Text("Scanning $code will no longer find this book.", color = Muted2) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    run {
                        submit("/barcodes/unlink", JSONObject().put("requestId", newRequestId()).put("code", code))
                        session.message = "Barcode $code removed"
                        changed()
                    }
                }) { Text("Remove", color = Danger, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel", color = Muted2) } }
        )
    }
}

@Composable
private fun StockTile(label: String, qty: Int, accent: Color, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 1.5.dp, border = BorderStroke(0.6.dp, GoldSoft)) {
        Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("%,d".format(qty), color = accent, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
            Text(label, color = Muted2, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Language as a dropdown of the catalogue's languages, with "New language…" for one not yet used. */
@Composable
private fun LanguagePicker(value: String, options: List<String>, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    if (custom) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoyalField(value, onChange, "New language", Modifier.weight(1f))
            TextButton(onClick = { custom = false }) { Text("List", color = Saffron) }
        }
        return
    }
    Box {
        Surface(
            onClick = { open = true }, shape = RoundedCornerShape(14.dp), color = Color.White,
            border = BorderStroke(1.dp, GoldSoft), modifier = Modifier.fillMaxWidth()
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Language", color = Muted2, style = MaterialTheme.typography.labelSmall)
                    Text(value.ifBlank { "Choose a language" }, color = if (value.isBlank()) Muted2 else Navy, fontWeight = FontWeight.SemiBold)
                }
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = Navy)
            }
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            (if (value.isNotBlank() && value !in options) listOf(value) + options else options).forEach { l ->
                DropdownMenuItem(text = { Text(l, color = if (l == value) Saffron else Navy) }, onClick = { onChange(l); open = false })
            }
            DropdownMenuItem(text = { Text("New language…", color = Saffron, fontWeight = FontWeight.SemiBold) }, onClick = { open = false; custom = true; onChange("") })
        }
    }
}

// ---------- Add book ----------

@Composable
private fun AddBookDialog(languages: List<String>, onDismiss: () -> Unit, onSave: (String, String, Int?, String) -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var language by remember { mutableStateOf(languages.firstOrNull().orEmpty()) }
    var price by remember { mutableStateOf("") }
    var barcode by remember { mutableStateOf("") }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val paise = rupeesToPaise(price)
    val valid = title.isNotBlank() && language.isNotBlank() && (price.isBlank() || (paise != null && paise >= 1))
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ivory,
        icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = Saffron) },
        title = { Text("Add a book", color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RoyalField(title, { title = it }, "Book name")
                LanguagePicker(language, languages, onChange = { language = it })
                RoyalField(price, { v -> price = v.filter { it.isDigit() || it == '.' } }, "Price (₹)", keyboard = KeyboardType.Decimal)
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
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(title.trim(), language.trim(), paise, normBarcode(barcode)) }) {
                Text("Add book", color = Saffron, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted2) } }
    )
}
