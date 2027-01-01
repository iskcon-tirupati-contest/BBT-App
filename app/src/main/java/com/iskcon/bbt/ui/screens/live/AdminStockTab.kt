package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.Success

/** Stock at every location: filter by place, search, lazy list (fast with thousands of rows). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AdminStockTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    onRefresh: () -> Unit,
    onlyPlace: String? = null, // one stall opened from the Stalls list: no place chips
    onBack: (() -> Unit)? = null
) {
    var filterId by rememberSaveable(onlyPlace) { mutableStateOf(onlyPlace ?: "all") }
    var search by rememberSaveable { mutableStateOf("") }
    var saved by rememberSaveable { mutableStateOf("") }
    val filter = remember(saved) { BookFilter.read(saved) }
    var language by rememberSaveable { mutableStateOf<String?>(null) }
    val quantity = { row: JSONObject -> row.optInt("quantity") }

    val locationById = remember(session.locations) { session.locations.associateBy { it.optString("id") } }
    // Everything at the chosen place that matches the search; the filters narrow it.
    val found = remember(session.stock, filterId, search, locationById) {
        session.stock.filter { row ->
            val locId = row.optString("location_id")
            val ok = when (filterId) {
                "all" -> true
                "godown" -> locationById[locId]?.optString("kind") == "godown"
                else -> locId == filterId
            }
            ok && (search.isBlank() || listOf("title", "sku", "isbn", "language").any { row.optString(it).contains(search.trim(), ignoreCase = true) } ||
                row.optJSONArray("barcodes")?.let { a -> (0 until a.length()).any { a.optString(it).contains(search.trim(), ignoreCase = true) } } == true)
        }.sortedBy { it.optString("title") }
    }
    val languages = remember(found, filter) { languageCounts(found.filter { filter.matches(it, hideEmpty = true, quantity) }) }
    val here = remember(found, language) { found.filter { language == null || it.optString("language").trim() == language } }
    val filtered = remember(here, filter) { here.filter { filter.matches(it, hideEmpty = true, quantity) } }
    // The super admin changes stock here: tap a book for its quantity, or use the buttons when one place is chosen.
    val chosenPlace = locationById[filterId]
    val chosen = chosenPlace?.takeIf { session.isSuperAdmin }
    var adding by remember(filterId) { mutableStateOf(false) }
    var clearing by remember(filterId) { mutableStateOf(false) }
    var codesOf by remember { mutableStateOf<JSONObject?>(null) }
    val mayScan = session.isSuperAdmin || session.isGodownKeeper
    var changing by remember { mutableStateOf<JSONObject?>(null) }

    LazyColumn(Modifier.fillMaxSize().background(Ivory), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "banner") {
            BarcodeBridge.linked // the count goes down with every scan
            StockBanner(
                chosenPlace?.let(::placeTitle) ?: if (filterId == "godown") "Godown" else "All places",
                listOf(
                    "Titles" to filtered.map { it.optString("book_id") }.distinct().size.toString(),
                    "No barcode" to filtered.filter(::hasNoBarcode).map { it.optString("book_id") }.distinct().size.toString(),
                    "Unpriced" to filtered.count { effectivePricePaise(it) <= 0 }.toString(),
                    "Zero qty" to here.count { it.optInt("quantity") <= 0 }.toString()
                ),
                stockTools(session, chosenPlace, onRefresh, onAdd = { adding = true }, onClear = { clearing = true }), onBack
            )
        }
        stickyHeader {
            Column(Modifier.fillMaxWidth().background(Ivory).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onlyPlace == null) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdminChip("All", filterId == "all") { filterId = "all" }
                    AdminChip("Godown", filterId == "godown") { filterId = "godown" }
                    session.locations.filter { it.optString("kind") == "godown" }.takeIf { it.size > 1 || session.isSuperAdmin }?.forEach { loc ->
                        AdminChip(loc.optString("name"), filterId == loc.optString("id")) { filterId = loc.optString("id") }
                    }
                    session.locations.filter { it.optString("kind") == "stall" }.forEach { loc ->
                        AdminChip(loc.optString("name"), filterId == loc.optString("id")) { filterId = loc.optString("id") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { CompactSearch(search, "Search title or barcode", trailing = { LanguageButton(language, languages) { language = it } }) { search = it } }
                    BookFilterButton(here, filter, hideEmpty = true, quantity) { saved = it.save() }
                }
                BookFilterPills(filter) { saved = it.save() }
            }
        }
        val pack = session.restockList("pending").filter { chosen != null && it.optString("locationId") == filterId }
        if (pack.isNotEmpty()) item(key = "restock") { RestockCard(session, pack) }
        if (filtered.isEmpty()) item { RoyalEmpty(Icons.Filled.Inventory, if (filter.count > 0) "No books match. Remove a filter to see more." else if (onlyPlace != null && search.isBlank()) "No books here yet. Tap Add stock." else "No stock for this filter") }
        items(filtered, key = { it.optString("location_id") + ":" + it.optString("book_id") }) { row ->
            val loc = locationById[row.optString("location_id")]
            val price = effectivePricePaise(row)
            val qty = row.optInt("quantity")
            RoyalCard(padding = 8, onClick = if (session.isSuperAdmin) ({ session.message = ""; changing = row }) else null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BookTile(row.optString("title"), row.optString("language"), 40.dp, dimmed = qty <= 0)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(row.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            buildAnnotatedString {
                                // The place is said only where books of several places are listed together.
                                if (chosenPlace == null) append("${loc?.optString("name").orEmpty().ifBlank { "?" }} • ")
                                if (row.optBoolean("pinned")) withStyle(SpanStyle(color = SaffronDeep, fontWeight = FontWeight.Bold)) { append("On top • ") }
                                append(row.optString("language") + " • ")
                                withStyle(SpanStyle(color = if (qty > 0) Success else Danger, fontWeight = FontWeight.Bold)) { append("Qty %,d".format(qty)) }
                                append(" • ")
                                val max = maxPricePaise(row)
                                if (price > 0) append(formatRupees(price) + if (max > 0) " – " + formatRupees(max) else "")
                                else withStyle(SpanStyle(color = Danger)) { append(if (max > 0) "No minimum – ${formatRupees(max)}" else "No price") }
                            },
                            color = Muted2, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (mayScan) {
                        BarcodeBridge.linked // only the button changes after a scan; the list stays where it is
                        val done = !hasNoBarcode(row)
                        ScanButton(done, row.optString("title")) { if (done) codesOf = row else BarcodeBridge.one = row }
                    }
                }
            }
        }
    }
    if (chosen != null && adding) AddStockDialog(session, chosen, run, submit) { adding = false }
    if (chosen != null && clearing) ClearDialog(session, chosen, run, submit) { clearing = false }
    codesOf?.let { row -> BarcodeDialog(session, row, run, onScan = { codesOf = null; BarcodeBridge.one = row }) { codesOf = null } }
    changing?.let { row -> QuantityDialog(session, row, run, submit) { changing = null } }
}

/** Every stall with its titles, books and value; tap one to see its books, change a count or add stock. */
@Composable
fun StallsStockSection(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    onRefresh: () -> Unit
) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    val stalls = remember(session.locations) { session.locations.filter { it.optString("kind") == "stall" }.sortedBy { it.optString("name").lowercase() } }
    val place = stalls.find { it.optString("id") == open }
    if (place != null) {
        androidx.activity.compose.BackHandler { open = null }
        AdminStockTab(session, run, submit, onRefresh, onlyPlace = place.optString("id"), onBack = { open = null })
        return
    }
    val byPlace = remember(session.stock) { session.stock.filter { it.optInt("quantity") > 0 }.groupBy { it.optString("location_id") } }
    fun books(rows: List<JSONObject>) = rows.sumOf { it.optInt("quantity") }
    fun value(rows: List<JSONObject>) = rows.sumOf { it.optInt("quantity").toLong() * effectivePricePaise(it) }
    val all = stalls.flatMap { byPlace[it.optString("id")].orEmpty() }
    val shown = stalls.filter { search.isBlank() || it.optString("name").contains(search.trim(), ignoreCase = true) }
    LazyColumn(Modifier.fillMaxSize().background(Ivory), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            RoyalHero("Books at the stalls", "%,d".format(books(all)), sub = "Tap a stall to see its books", figures = listOf(
                "Stalls" to stalls.size.toString(),
                "Empty" to stalls.count { byPlace[it.optString("id")].isNullOrEmpty() }.toString(),
                "Value" to formatRupees(value(all))
            ))
        }
        item {
            CompactSearch(search, "Search stall") { search = it }
        }
        if (shown.isEmpty()) item { RoyalEmpty(Icons.Filled.Inventory, "No stall with this name") }
        items(shown, key = { it.optString("id") }) { stall ->
            val rows = byPlace[stall.optString("id")].orEmpty()
            RoyalCard(padding = 14, onClick = { session.message = ""; open = stall.optString("id") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stall.optString("name"), color = Navy, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (rows.isEmpty()) "No books yet" else "%,d %s • %s".format(rows.size, if (rows.size == 1) "title" else "titles", formatRupees(value(rows))), color = Muted2, style = MaterialTheme.typography.bodySmall)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("%,d".format(books(rows)), color = if (rows.isEmpty()) Danger else Success, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                        Text("books", color = Muted2, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
