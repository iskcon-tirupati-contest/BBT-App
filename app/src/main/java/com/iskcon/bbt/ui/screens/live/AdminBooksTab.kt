package com.iskcon.bbt.ui.screens.live

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

/** Which stock counts: everywhere, the godown, or the stalls. */
private enum class Place(val label: String) { All("All"), Godown("In godown"), Stalls("In stalls") }

/** One status at a time: picking one clears the others. */
private enum class Status(val label: String) { Any("Any"), InStock("In stock"), OutOfStock("Out of stock"), NotSelling("Not selling") }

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
internal fun newSku() = "BBT-" + UUID.randomUUID().toString().replace("-", "").take(20)

internal fun paiseToRupeesText(p: Int) = if (p > 0) (p / 100.0).toString().removeSuffix(".0") else ""

private val GoldGradient = Brush.verticalGradient(listOf(Color(0xFFFFD976), Color(0xFFF5B83D), Color(0xFFE09A1F)))

/**
 * Books (admin): search (with the language inside the search bar), one status filter, a place switch,
 * and a royal page per book. The list and a book page swap with a soft zoom.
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
    var status by rememberSaveable { mutableStateOf(Status.Any) }
    var place by rememberSaveable { mutableStateOf(Place.All) }
    var saved by rememberSaveable { mutableStateOf("") }

    suspend fun refreshBooks() { session.books = rows(request("/books", session.token)) }

    AnimatedContent(
        targetState = openBookId,
        transitionSpec = {
            val opening = targetState != null
            if (opening) {
                (fadeIn(tween(320)) + scaleIn(tween(380, easing = FastOutSlowInEasing), initialScale = 0.9f) + slideInVertically(tween(380)) { it / 14 }) togetherWith
                    (fadeOut(tween(200)) + scaleOut(tween(300), targetScale = 1.05f))
            } else {
                (fadeIn(tween(300)) + scaleIn(tween(360, easing = FastOutSlowInEasing), initialScale = 1.06f)) togetherWith
                    (fadeOut(tween(200)) + scaleOut(tween(300), targetScale = 0.9f) + slideOutVertically(tween(300)) { it / 14 })
            }
        },
        label = "booksPage"
    ) { id ->
        if (id != null) {
            BookPage(bookId = id, session = session, run = run, submit = submit, onClose = { openBookId = null }, refreshBooks = { refreshBooks() })
        } else {
            BooksList(
                session, run, submit,
                search = search, onSearch = { search = it },
                language = language, onLanguage = { language = it },
                status = status, onStatus = { status = it },
                place = place, onPlace = { place = it },
                filter = remember(saved) { BookFilter.read(saved) }, onFilter = { saved = it.save() },
                refreshBooks = { refreshBooks() }, onOpen = { openBookId = it }
            )
        }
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
    status: Status, onStatus: (Status) -> Unit,
    place: Place, onPlace: (Place) -> Unit,
    filter: BookFilter, onFilter: (BookFilter) -> Unit,
    refreshBooks: suspend () -> Unit,
    onOpen: (String) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var inactive by remember { mutableStateOf<List<JSONObject>?>(null) }
    var creating by remember { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }

    // While searching, the bottom bar steps aside so more results fit; it comes back when the search is cleared or the list closes.
    val searching = searchFocused || search.isNotEmpty()
    LaunchedEffect(searching) { session.adminFullScreen = searching }
    DisposableEffect(Unit) { onDispose { session.adminFullScreen = false } }
    BackHandler(enabled = searching) { onSearch(""); focusManager.clearFocus() }

    val notSelling = status == Status.NotSelling
    LaunchedEffect(notSelling) {
        if (notSelling && inactive == null) run { inactive = rows(request("/books/inactive", session.token)) }
    }

    val books = session.books
    val languages = remember(books) { languagesOf(books) }
    val languageCounts = remember(books) { books.groupingBy { it.optString("language").trim() }.eachCount() }
    val source = if (notSelling) inactive.orEmpty() else books
    val quantity = { b: JSONObject -> qtyIn(b, place) }
    val found = remember(source, search, language, status, place, BookFlag.NoQuantity in filter.flags) {
        val q = search.trim()
        source.filter { b ->
            val qty = qtyIn(b, place)
            (q.isEmpty() || b.optString("title").contains(q, ignoreCase = true) ||
                (looksLikeBarcode(q) && codesOf(b).any { it.contains(normBarcode(q)) })) &&
                (language == null || b.optString("language").trim().equals(language, ignoreCase = true)) &&
                when (status) {
                    Status.InStock -> qty > 0
                    Status.OutOfStock -> qty <= 0
                    Status.Any, Status.NotSelling -> place == Place.All || qty > 0 || BookFlag.NoQuantity in filter.flags
                }
        }
    }
    val filtered = remember(found, filter) { found.filter { filter.matches(it, hideEmpty = false, quantity) } }

    /** Camera scan for one book without a barcode; the scanned code is linked straight to it. */
    fun scanFor(book: JSONObject) {
        GmsBarcodeScanning.getClient(context).startScan()
            .addOnSuccessListener { b ->
                val code = normBarcode(b.rawValue.orEmpty())
                if (code.length < 4) { session.message = "That scan was too short for a barcode"; return@addOnSuccessListener }
                run {
                    submit("/barcodes", JSONObject().put("requestId", newRequestId()).put("bookId", book.optString("id")).put("code", code))
                    session.message = "Barcode $code linked to ${book.optString("title")}"
                    refreshBooks()
                }
            }
            .addOnFailureListener { session.message = "Camera scan unavailable: ${it.message}" }
    }

    LazyColumn(Modifier.fillMaxSize().background(Ivory), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "catalogue") {
            CatalogueCard(
                titles = books.size,
                godownUnits = books.sumOf { it.optInt("godown_qty") }, stallUnits = books.sumOf { it.optInt("stall_qty") },
                languages = languages.size, onAdd = { creating = true },
                modifier = Modifier.staggerIn(0)
            )
        }
        stickyHeader(key = "filters") {
            Column(Modifier.fillMaxWidth().background(Ivory).padding(vertical = 6.dp).staggerIn(1), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BookSearch(
                    query = search, hint = "Search ${"%,d".format(source.size)} books", onChange = onSearch, onFocus = { searchFocused = it },
                    language = language, languages = languages, counts = languageCounts, onLanguage = onLanguage
                )
                StatusChips(status, onStatus)
                PlaceTabs(place, onPlace)
                BookFilterBar(found, filter, hideEmpty = false, quantity, onFilter)
            }
        }
        if (filtered.isEmpty()) item(key = "empty") {
            RoyalEmpty(
                Icons.AutoMirrored.Filled.MenuBook,
                when {
                    notSelling && inactive == null -> "Loading…"
                    notSelling -> "Every book is on sale"
                    books.isEmpty() -> "No books yet. Tap New book."
                    else -> "No books match"
                }
            )
        }
        itemsIndexed(filtered, key = { _, b -> b.optString("id") }) { i, book ->
            val canScan = !notSelling && book.optBoolean("active", true) && codesOf(book).isEmpty()
            BookRow(
                book, qtyIn(book, place), session.token,
                onScan = if (canScan) ({ scanFor(book) }) else null,
                onClick = { focusManager.clearFocus(); onOpen(book.optString("id")) },
                modifier = Modifier.staggerIn(minOf(i, 10) + 2, stepMs = 45)
            )
        }
    }

    if (creating) AddBookDialog(languages, onDismiss = { creating = false }) { title, lang, paise, barcode, cover ->
        run {
            val body = JSONObject().put("requestId", newRequestId()).put("title", title).put("language", lang).put("sku", newSku())
            if (paise != null && paise > 0) body.put("pricePaise", paise)
            if (barcode.isNotBlank()) body.put("barcode", barcode)
            val r = submit("/books/create", body)
            val newId = r.optJSONObject("book")?.optString("id").orEmpty()
            if (cover != null && newId.isNotBlank()) {
                val b64 = withContext(Dispatchers.Default) { coverToBase64(cover) }
                val c = JSONObject(request("/books/cover", session.token, JSONObject().put("requestId", newRequestId()).put("bookId", newId).put("photo", b64)))
                c.optString("coverId").takeIf { it.isNotBlank() && it != "null" }?.let { cacheCover(it, cover) }
            }
            session.message = "Book added: $title"
            creating = false
            refreshBooks()
            if (newId.isNotBlank()) onOpen(newId)
        }
    }
}

/** Slim navy card: total titles and a gold New book button, then G / S / L figures in one line, with a slow shine. */
@Composable
private fun CatalogueCard(titles: Int, godownUnits: Int, stallUnits: Int, languages: Int, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(20.dp), ambientColor = NavyDeep, spotColor = NavyDeep).clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(NavyDeep, Navy, Color(0xFF2B4C80)))).shine(periodMs = 5200, alpha = 0.12f)
    ) {
        RotatingMandala(Modifier.size(120.dp).align(Alignment.CenterEnd).offset(x = 30.dp), alpha = 0.08f)
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("CATALOGUE", color = GoldSoft, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Row(verticalAlignment = Alignment.Bottom) {
                        AnimatedCount(titles.toLong(), MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold), Color.White)
                        Text(" titles", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 3.dp))
                    }
                }
                NewBookButton(onAdd)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniFigure(godownUnits, "G", Modifier.weight(1f))
                MiniFigure(stallUnits, "S", Modifier.weight(1f))
                MiniFigure(languages, "L", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MiniFigure(value: Int, letter: String, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(12.dp), color = Color.White.copy(alpha = 0.10f), border = BorderStroke(0.6.dp, Gold.copy(alpha = 0.25f))) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            AnimatedCount(value.toLong(), MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), Color.White)
            Text(" $letter", color = Gold, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
        }
    }
}

/** Gold pill on the navy card, with a soft breathing glow. */
@Composable
private fun NewBookButton(onClick: () -> Unit) {
    Box(
        Modifier.shadow(8.dp, RoundedCornerShape(50), ambientColor = Gold, spotColor = Gold).clip(RoundedCornerShape(50))
            .background(GoldGradient).shine(periodMs = 2600, alpha = 0.35f)
            .bouncyClick(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = NavyDeep, modifier = Modifier.size(18.dp))
            Text(" New book", color = NavyDeep, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * 44dp search pill across the whole row: search icon, the text, an × to clear, and a language badge
 * ("ALL", "EN", "TE"…) that opens a royal language menu.
 */
@Composable
private fun BookSearch(
    query: String, hint: String, onChange: (String) -> Unit, onFocus: (Boolean) -> Unit,
    language: String?, languages: List<String>, counts: Map<String, Int>, onLanguage: (String?) -> Unit
) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val border by animateColorAsState(if (focused) Gold else GoldSoft, tween(220), label = "searchBorder")
    val lift by animateDpAsState(if (focused) 5.dp else 1.dp, label = "searchLift")
    Surface(shape = RoundedCornerShape(50), color = Color.White, border = BorderStroke(if (focused) 1.5.dp else 1.dp, border), shadowElevation = lift, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = if (focused) Saffron else Navy, modifier = Modifier.size(20.dp))
            Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text(hint, color = Muted2, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                BasicTextField(
                    query, onChange, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Navy),
                    cursorBrush = SolidColor(Saffron),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
                )
            }
            AnimatedVisibility(query.isNotEmpty(), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                Box(Modifier.size(32.dp).clip(CircleShape).bouncyClick { onChange("") }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(Muted2.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = Navy, modifier = Modifier.size(14.dp))
                    }
                }
            }
            Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(24.dp).background(GoldSoft))
            Box {
                val on = language != null
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(if (on) GoldGradient else Brush.linearGradient(listOf(Navy.copy(alpha = 0.06f), Navy.copy(alpha = 0.06f))))
                        .bouncyClick { menu = true }.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(languageShort(language), color = if (on) NavyDeep else Navy, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Choose language", tint = if (on) NavyDeep else Navy, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    menu, onDismissRequest = { menu = false },
                    modifier = Modifier.width(260.dp).heightIn(max = 420.dp).background(Ivory).border(1.dp, GoldSoft, RoundedCornerShape(4.dp))
                ) {
                    Text(
                        "Choose a language", color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Gold, Color.Transparent))))
                    LanguageMenuItem("All languages", "ALL", counts.values.sum(), language == null) { onLanguage(null); menu = false }
                    languages.forEach { l -> LanguageMenuItem(l, languageShort(l), counts[l] ?: 0, l == language) { onLanguage(l); menu = false } }
                }
            }
        }
    }
}

@Composable
private fun LanguageMenuItem(name: String, short: String, count: Int, chosen: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(name, color = Navy, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(if (chosen) GoldGradient else Brush.linearGradient(listOf(GoldSoft.copy(alpha = 0.4f), GoldSoft.copy(alpha = 0.4f)))),
                contentAlignment = Alignment.Center
            ) {
                if (chosen) Icon(Icons.Filled.Check, contentDescription = null, tint = NavyDeep, modifier = Modifier.size(16.dp))
                else Text(short, color = Navy, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        },
        trailingIcon = { Text("%,d".format(count), color = Muted2, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold) },
        onClick = onClick
    )
}

/** In stock / Out of stock / Not selling: one group, one choice; tap the chosen one again to clear it. */
@Composable
private fun StatusChips(selected: Status, onSelect: (Status) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Status.InStock, Status.OutOfStock, Status.NotSelling).forEach { s ->
            val on = s == selected
            val bg by animateColorAsState(if (on) Navy else Color.White, tween(240), label = "statusBg")
            val fg by animateColorAsState(if (on) GoldSoft else Navy, tween(240), label = "statusFg")
            val scale by animateFloatAsState(if (on) 1.03f else 1f, spring(dampingRatio = 0.5f), label = "statusScale")
            Surface(
                Modifier.weight(1f).graphicsLayer { scaleX = scale; scaleY = scale }.bouncyClick { onSelect(if (on) Status.Any else s) },
                shape = RoundedCornerShape(50), color = bg,
                border = BorderStroke(if (on) 1.dp else 0.8.dp, if (on) Gold else Gold.copy(alpha = 0.5f)),
                shadowElevation = if (on) 3.dp else 0.dp
            ) {
                Text(s.label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    modifier = Modifier.padding(vertical = 8.dp).fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

/** All / In godown / In stalls, full width, with a navy pill that glides to the chosen one. */
@Composable
private fun PlaceTabs(selected: Place, onSelect: (Place) -> Unit) {
    Surface(shape = RoundedCornerShape(50), color = Color.White, border = BorderStroke(0.8.dp, Gold.copy(alpha = 0.5f)), modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.padding(3.dp).fillMaxWidth().height(34.dp)) {
            val slot = maxWidth / Place.values().size
            val x by animateDpAsState(slot * selected.ordinal, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow), label = "placeX")
            Box(Modifier.offset(x = x).width(slot).fillMaxHeight().clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(NavyDeep, Navy))))
            Row(Modifier.fillMaxSize()) {
                Place.values().forEach { p ->
                    val fg by animateColorAsState(if (p == selected) GoldSoft else Navy, tween(240), label = "placeFg")
                    Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50)).bouncyClick { onSelect(p) }, contentAlignment = Alignment.Center) {
                        Text(p.label, color = fg, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * Name, language and price. Only what needs attention is marked: a red cross when out of stock,
 * "No price" in red, and a gold scan button when the book has no barcode yet.
 */
@Composable
private fun BookRow(book: JSONObject, qty: Int, token: String, onScan: (() -> Unit)?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val price = bookPrice(book)
    RoyalCard(modifier = modifier, onClick = onClick, padding = 10) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookThumb(book, token, 46.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(book.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(book.optString("language"), color = Muted2, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            Text(if (price > 0) formatRupees(price) else "No price", color = if (price > 0) Navy else Danger, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
            if (qty <= 0) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Filled.Cancel, contentDescription = "Out of stock", tint = Danger.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
            }
            if (onScan != null) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(38.dp).shadow(3.dp, RoundedCornerShape(12.dp), ambientColor = Gold, spotColor = Gold).clip(RoundedCornerShape(12.dp))
                        .background(Brush.verticalGradient(listOf(Color(0xFFFFF4D6), Color(0xFFFFE3A0))))
                        .border(1.5.dp, Color(0xFFE0A12A), RoundedCornerShape(12.dp))
                        .bouncyClick(onClick = onScan),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan a barcode for ${book.optString("title")}", tint = Navy, modifier = Modifier.size(20.dp)) }
            }
        }
    }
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
    LaunchedEffect(bookId) { run { detail = JSONObject(request("/books/$bookId/detail", session.token)) } }

    suspend fun changed() {
        detail = JSONObject(request("/books/$bookId/detail", session.token))
        refreshBooks()
    }

    val d = detail
    if (d == null) {
        Column(Modifier.fillMaxSize().background(Ivory).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BackRow(onClose)
            Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(24.dp)).shimmer())
            Box(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(18.dp)).shimmer())
            Box(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(18.dp)).shimmer())
        }
    } else {
        BookEditor(d, bookId, session, run, submit, onClose, changed = { changed() })
    }
}

@Composable
private fun BackRow(onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(Navy.copy(alpha = 0.08f)).bouncyClick(onClick = onClose),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to books", tint = Navy, modifier = Modifier.size(20.dp)) }
        Text("All books", color = Navy, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Serif, modifier = Modifier.padding(start = 10.dp))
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
    val coverId = book.optString("cover_id").takeIf { it.isNotBlank() && it != "null" }
    val coverImage = rememberCover(coverId, session.token)

    // Editable copy, reset whenever the server copy changes (after a save).
    var title by remember(d) { mutableStateOf(book.optString("title")) }
    var language by remember(d) { mutableStateOf(book.optString("language")) }
    var rupees by remember(d) { mutableStateOf(paiseToRupeesText(currentPrice)) }
    val currentMax = book.optInt("max_price_paise")
    val currentOffer = book.optBoolean("offer_item")
    var maxRupees by remember(d) { mutableStateOf(paiseToRupeesText(currentMax)) }
    var offerItem by remember(d) { mutableStateOf(currentOffer) }
    val currentFeatured = book.optBoolean("shop_featured")
    val currentAbout = book.optString("description").takeIf { it != "null" }.orEmpty()
    var featured by remember(d) { mutableStateOf(currentFeatured) }
    var about by remember(d) { mutableStateOf(currentAbout) }
    val storeChanged = featured != currentFeatured || about.trim() != currentAbout.trim()
    var priceFrom by remember(d) { mutableStateOf(today.toString()) }
    var scan by remember { mutableStateOf("") }
    var confirmOff by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    var coverMenu by remember { mutableStateOf(false) }

    val paise = rupeesToPaise(rupees)
    val maxPaise = if (maxRupees.isBlank()) 0 else rupeesToPaise(maxRupees) ?: -1
    val maxOk = maxPaise == 0 || maxPaise > maxOf(paise ?: 0, currentPrice.takeIf { priceFrom != today.toString() } ?: 0)
    val offerChanged = maxPaise != currentMax || offerItem != currentOffer
    val detailsChanged = title.trim() != book.optString("title") || language.trim() != book.optString("language")
    val priceChanged = paise != null && paise >= 1 && paise != currentPrice
    val valid = title.isNotBlank() && language.isNotBlank() && (rupees.isBlank() || (paise != null && paise >= 1)) && maxOk
    val dirty = detailsChanged || priceChanged || offerChanged || storeChanged

    val languages = remember(session.books) { languagesOf(session.books) }
    val stock = d.optJSONArray("stock").objects()
    val godown = stock.filter { it.optString("kind") == "godown" }.sumOf { it.optInt("quantity") }
    val stalls = stock.filter { it.optString("kind") != "godown" }.sumOf { it.optInt("quantity") }
    val prices = d.optJSONArray("prices").objects()
    val upcoming = prices.filter { it.optBoolean("upcoming") }

    fun uploadCover(bmp: Bitmap?) = run {
        val body = JSONObject().put("requestId", newRequestId()).put("bookId", bookId)
        if (bmp == null) body.put("photo", JSONObject.NULL) else body.put("photo", withContext(Dispatchers.Default) { coverToBase64(bmp) })
        val r = JSONObject(request("/books/cover", session.token, body))
        if (bmp != null) r.optString("coverId").takeIf { it.isNotBlank() && it != "null" }?.let { cacheCover(it, bmp) }
        session.message = if (bmp == null) "Cover removed" else "Cover saved"
        changed()
    }
    val picker = rememberCoverPicker(onPicked = { uploadCover(it) }, onError = { session.message = it })

    fun save() = run {
        if (detailsChanged) {
            submit("/books/update", JSONObject().put("requestId", newRequestId()).put("bookId", bookId)
                .put("title", title.trim()).put("language", language.trim()))
        }
        if (priceChanged) {
            submit("/books/price", JSONObject().put("requestId", newRequestId()).put("bookId", bookId).put("pricePaise", paise).put("effectiveFrom", priceFrom))
        }
        if (offerChanged) {
            submit("/books/offer-setup", JSONObject().put("requestId", newRequestId()).put("bookId", bookId)
                .put("maxPricePaise", if (maxPaise > 0) maxPaise else JSONObject.NULL).put("offerItem", offerItem))
        }
        if (storeChanged) {
            submit("/shop/admin/books", JSONObject().put("requestId", newRequestId()).put("bookId", bookId).put("featured", featured).put("description", about.trim()))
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

    // The cover swings in like a book being turned towards you.
    val swing = remember { Animatable(-38f) }
    LaunchedEffect(Unit) { swing.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow)) }

    Column(Modifier.fillMaxSize().background(Ivory)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BackRow(onClose)

            // Hero: cover (tap to add or change), name, language, price and the On sale switch.
            Box(
                Modifier.fillMaxWidth().shadow(12.dp, RoundedCornerShape(26.dp), ambientColor = NavyDeep, spotColor = NavyDeep).clip(RoundedCornerShape(26.dp))
                    .background(Brush.linearGradient(listOf(NavyDeep, Navy, Color(0xFF2B4C80)))).staggerIn(0)
            ) {
                RotatingMandala(Modifier.size(220.dp).align(Alignment.TopEnd).offset(x = 70.dp, y = (-50).dp), alpha = 0.10f)
                Column(Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BookCover(
                            title.ifBlank { book.optString("title") }, language, 150.dp, dimmed = !active, image = coverImage, badge = true,
                            modifier = Modifier
                                .graphicsLayer { rotationY = swing.value; cameraDistance = 14f * density; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }
                                .shadow(14.dp, RoundedCornerShape(10.dp), ambientColor = Color.Black, spotColor = Color.Black)
                                .bouncyClick { coverMenu = true }
                        )
                        Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(title.ifBlank { book.optString("title") }, color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            Text(language, color = GoldSoft, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (currentPrice > 0) formatRupees(currentPrice) else "No price yet",
                                color = if (currentPrice > 0) Color.White else Color(0xFFFFC46B),
                                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Surface(shape = RoundedCornerShape(16.dp), color = Color.White.copy(alpha = 0.10f), border = BorderStroke(0.6.dp, Gold.copy(alpha = 0.35f))) {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            PulseDot(if (active) Success else Danger, 8.dp)
                            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                Text(if (active) "On sale" else "Not selling", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text(if (active) "Sellers can find and sell it" else "Hidden from sellers", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                            }
                            Switch(
                                checked = active,
                                onCheckedChange = { on -> if (on) setActive(true) else confirmOff = true },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White, checkedTrackColor = Success,
                                    uncheckedThumbColor = GoldSoft, uncheckedTrackColor = Color.White.copy(alpha = 0.15f), uncheckedBorderColor = GoldSoft
                                )
                            )
                        }
                    }
                }
            }

            // Stock
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.staggerIn(1)) {
                StockTile("Total", godown + stalls, Navy, Modifier.weight(1f))
                StockTile("In godown", godown, Saffron, Modifier.weight(1f))
                if (stalls > 0) StockTile("In stalls", stalls, Success, Modifier.weight(1f))
            }
            if (stock.size > 1) RoyalCard(padding = 12, modifier = Modifier.staggerIn(2)) {
                stock.forEach { s -> KeyValue(s.optString("name"), "%,d".format(s.optInt("quantity"))) }
            }

            // Details
            Column(Modifier.staggerIn(3), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Details")
                RoyalCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        RoyalField(title, { title = it }, "Book name")
                        LanguagePicker(language, languages, onChange = { language = it })
                        RoyalField(rupees, { v -> rupees = v.filter { it.isDigit() || it == '.' } }, "Minimum price (₹)", keyboard = KeyboardType.Decimal)
                        RoyalField(maxRupees, { v -> maxRupees = v.filter { it.isDigit() || it == '.' } }, "Maximum price (₹, optional)", keyboard = KeyboardType.Decimal)
                        if (!maxOk) Text("The maximum must be more than the minimum price", color = Danger, style = MaterialTheme.typography.bodySmall)
                        else Muted("At the maximum price, the extra can be given back as free offers. What is left is a donation.")
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Show in Available offers", color = Navy, fontWeight = FontWeight.SemiBold)
                                Muted("For posters, magazines and other free items")
                            }
                            Switch(checked = offerItem, onCheckedChange = { offerItem = it })
                        }
                        AnimatedVisibility(priceChanged) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                RoyalDateField("New price applies from", priceFrom, { priceFrom = it }, Modifier.fillMaxWidth(), minDate = today)
                                if (LocalDate.parse(priceFrom).isAfter(today) && currentPrice > 0) Muted("Sellers keep ${formatRupees(currentPrice)} until ${prettyDate(priceFrom)}.")
                            }
                        }
                        upcoming.forEach { p ->
                            RoyalTag("Coming: ${formatRupees(p.optInt("price_paise"))} from ${prettyDate(p.optString("effective_from"))}", Saffron)
                        }
                        if (prices.size > 1) {
                            TextButton(onClick = { showHistory = !showHistory }) { Text(if (showHistory) "Hide price history" else "Price history (${prices.size})", color = Saffron) }
                            AnimatedVisibility(showHistory) {
                                Column { prices.forEach { p -> KeyValue(prettyDate(p.optString("effective_from")), formatRupees(p.optInt("price_paise"))) } }
                            }
                        }
                    }
                }
            }

            // Online store
            Column(Modifier.staggerIn(4), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Online store")
                RoyalCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Muted(if (active && currentPrice > 0) "Shown on the online store at ${formatRupees(maxOf(currentPrice, currentMax))}." else "Not on the online store: it needs a price and must be on sale.")
                        RoyalSwitchRow("Show on the store's home page", "Featured books come first", featured) { featured = it }
                        RoyalField(about, { about = it.take(4000) }, "About this book (for customers)", singleLine = false)
                    }
                }
            }

            // Barcodes
            Column(Modifier.staggerIn(4), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            }
            Spacer(Modifier.height(8.dp))
        }

        // Save bar rises only when something was changed.
        AnimatedVisibility(dirty, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            Surface(color = Color.White, shadowElevation = 12.dp, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        title = book.optString("title"); language = book.optString("language"); rupees = paiseToRupeesText(currentPrice); maxRupees = paiseToRupeesText(currentMax); offerItem = currentOffer; featured = currentFeatured; about = currentAbout; priceFrom = today.toString()
                    }) { Text("Undo", color = Muted2) }
                    Spacer(Modifier.weight(1f))
                    SaffronButton("Save changes", enabled = valid && !session.busy && session.pending.isEmpty(), onClick = { save() })
                }
            }
        }
    }

    if (coverMenu) CoverPickerDialog(hasCover = coverId != null, picker = picker, onDismiss = { coverMenu = false }, onRemove = { uploadCover(null) })
    if (confirmOff) AlertDialog(
        onDismissRequest = { confirmOff = false },
        containerColor = Ivory,
        title = { Text("Stop selling this book?", color = Navy, fontFamily = FontFamily.Serif) },
        text = { Text("${book.optString("title")} will be hidden from sellers and stock pages. Its history stays, and you can put it back on sale any time from Not selling.", color = Muted2) },
        confirmButton = { TextButton(onClick = { confirmOff = false; setActive(false) }) { Text("Stop selling", color = Danger, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { confirmOff = false }) { Text("Cancel", color = Muted2) } }
    )
    removing?.let { code ->
        AlertDialog(
            onDismissRequest = { removing = null },
            containerColor = Ivory,
            title = { Text("Remove barcode $code?", color = Navy, fontFamily = FontFamily.Serif) },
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
    Surface(modifier, shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 2.dp, border = BorderStroke(0.6.dp, GoldSoft)) {
        Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedCount(qty.toLong(), MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif), accent)
            Box(Modifier.padding(vertical = 4.dp).width(22.dp).height(2.dp).clip(RoundedCornerShape(50)).background(accent.copy(alpha = 0.5f)))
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
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(GoldGradient), contentAlignment = Alignment.Center) {
                    Text(languageShort(value.ifBlank { null }), color = NavyDeep, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Language", color = Muted2, style = MaterialTheme.typography.labelSmall)
                    Text(value.ifBlank { "Choose a language" }, color = if (value.isBlank()) Muted2 else Navy, fontWeight = FontWeight.SemiBold)
                }
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = Navy)
            }
        }
        DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 380.dp).background(Ivory)) {
            (if (value.isNotBlank() && value !in options) listOf(value) + options else options).forEach { l ->
                DropdownMenuItem(text = { Text(l, color = if (l == value) Saffron else Navy, fontWeight = if (l == value) FontWeight.Bold else FontWeight.Normal) }, onClick = { onChange(l); open = false })
            }
            DropdownMenuItem(text = { Text("New language…", color = Saffron, fontWeight = FontWeight.SemiBold) }, onClick = { open = false; custom = true; onChange("") })
        }
    }
}

// ---------- Add book ----------

/**
 * Premium "Add a book" sheet: a navy header with a live cover preview (tap it to add a photo),
 * then name, language, price and an optional barcode. Pops in with a spring.
 */
@Composable
internal fun AddBookDialog(languages: List<String>, onDismiss: () -> Unit, askPrice: Boolean = true, problem: String? = null, onSave: (String, String, Int?, String, Bitmap?) -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var language by remember { mutableStateOf(languages.firstOrNull().orEmpty()) }
    var price by remember { mutableStateOf("") }
    var barcode by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var cover by remember { mutableStateOf<Bitmap?>(null) }
    var coverMenu by remember { mutableStateOf(false) }
    val picker = rememberCoverPicker(onPicked = { cover = it }, onError = { note = it })
    val paise = rupeesToPaise(price)
    val valid = title.isNotBlank() && language.isNotBlank() && (price.isBlank() || (paise != null && paise >= 1))

    val pop = remember { Animatable(0.88f) }
    val swing = remember { Animatable(-30f) }
    LaunchedEffect(Unit) {
        pop.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow))
    }
    LaunchedEffect(Unit) { delay(120); swing.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessLow)) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp), color = Ivory, border = BorderStroke(1.dp, Gold.copy(alpha = 0.6f)), shadowElevation = 18.dp,
            modifier = Modifier.fillMaxWidth().graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = ((pop.value - 0.88f) / 0.12f).coerceIn(0f, 1f) }
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // Header with the live cover
                Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(NavyDeep, Navy, Color(0xFF2B4C80))))) {
                    RotatingMandala(Modifier.size(180.dp).align(Alignment.TopEnd).offset(x = 60.dp, y = (-40).dp), alpha = 0.12f)
                    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        BookCover(
                            title, language, 112.dp, dimmed = false, image = remember(cover) { cover?.asImageBitmap() }, badge = true,
                            modifier = Modifier
                                .graphicsLayer { rotationY = swing.value; cameraDistance = 14f * density; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }
                                .shadow(12.dp, RoundedCornerShape(10.dp))
                                .bouncyClick { coverMenu = true }
                        )
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text("NEW TITLE", color = GoldSoft, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                            Text("Add a book", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                            Text("Tap the cover to add a photo", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(2.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Gold, Color.Transparent))))

                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    RoyalField(title, { title = it }, "Book name")
                    LanguagePicker(language, languages, onChange = { language = it })
                    if (askPrice) RoyalField(price, { v -> price = v.filter { it.isDigit() || it == '.' } }, "Price (₹), can be set later", keyboard = KeyboardType.Decimal)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RoyalField(barcode, { barcode = it }, "Barcode (optional)", Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.size(50.dp).shadow(3.dp, RoundedCornerShape(14.dp), ambientColor = Gold, spotColor = Gold).clip(RoundedCornerShape(14.dp))
                                .background(Brush.verticalGradient(listOf(Color(0xFFFFF4D6), Color(0xFFFFE3A0))))
                                .border(1.5.dp, Color(0xFFE0A12A), RoundedCornerShape(14.dp))
                                .bouncyClick {
                                    GmsBarcodeScanning.getClient(context).startScan()
                                        .addOnSuccessListener { b -> b.rawValue?.let { barcode = normBarcode(it) } }
                                        .addOnFailureListener { note = "Camera scan unavailable: ${it.message}" }
                                },
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan barcode", tint = Navy) }
                    }
                    (problem ?: note)?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodySmall) }

                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDismiss) { Text("Cancel", color = Muted2) }
                        Spacer(Modifier.weight(1f))
                        val alpha by animateFloatAsState(if (valid) 1f else 0.45f, label = "addAlpha")
                        Box(
                            Modifier.graphicsLayer { this.alpha = alpha }
                                .shadow(if (valid) 8.dp else 0.dp, RoundedCornerShape(50), ambientColor = Gold, spotColor = Gold)
                                .clip(RoundedCornerShape(50)).background(GoldGradient)
                                .bouncyClick(enabled = valid) { onSave(title.trim(), language.trim(), paise, normBarcode(barcode), cover) }
                                .padding(horizontal = 22.dp, vertical = 12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Check, contentDescription = null, tint = NavyDeep, modifier = Modifier.size(18.dp))
                                Text(" Add book", color = NavyDeep, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
    if (coverMenu) CoverPickerDialog(hasCover = cover != null, picker = picker, onDismiss = { coverMenu = false }, onRemove = { cover = null })
}
