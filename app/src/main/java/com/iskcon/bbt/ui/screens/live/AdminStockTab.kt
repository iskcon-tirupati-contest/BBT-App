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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Success

/** Stock at every location: filter by place, search, lazy list (fast with thousands of rows). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AdminStockTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    onRefresh: () -> Unit,
    onlyPlace: String? = null // one stall opened from the Stalls list: no place chips
) {
    var filterId by rememberSaveable(onlyPlace) { mutableStateOf(onlyPlace ?: "all") }
    var search by rememberSaveable { mutableStateOf("") }
    var saved by rememberSaveable { mutableStateOf("") }
    val filter = remember(saved) { BookFilter.read(saved) }
    val quantity = { row: JSONObject -> row.optInt("quantity") }

    val locationById = remember(session.locations) { session.locations.associateBy { it.optString("id") } }
    // Everything at the chosen place that matches the search; the filters narrow it.
    val here = remember(session.stock, filterId, search, locationById) {
        session.stock.filter { row ->
            val locId = row.optString("location_id")
            val ok = when (filterId) {
                "all" -> true
                "godown" -> locationById[locId]?.optString("kind") == "godown"
                else -> locId == filterId
            }
            ok && (search.isBlank() || listOf("title", "sku", "isbn", "language").any { row.optString(it).contains(search, ignoreCase = true) })
        }.sortedBy { it.optString("title") }
    }
    val filtered = remember(here, filter) { here.filter { filter.matches(it, hideEmpty = true, quantity) } }
    // The super admin changes stock here: tap a book for its quantity, or use the buttons when one place is chosen.
    val chosen = locationById[filterId]?.takeIf { session.isSuperAdmin }
    var changing by remember { mutableStateOf<JSONObject?>(null) }
    val totalQty = filtered.sumOf { it.optInt("quantity") }
    val totalValue = filtered.sumOf { it.optInt("quantity").toLong() * effectivePricePaise(it) }

    LazyColumn(Modifier.fillMaxSize().background(Ivory), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            RoyalHero(
                "Stock value", formatRupees(totalValue),
                sub = "%,d units • %d rows".format(totalQty, filtered.size),
                figures = listOf(
                    "Titles" to filtered.map { it.optString("book_id") }.distinct().size.toString(),
                    "Unpriced" to filtered.count { effectivePricePaise(it) <= 0 }.toString(),
                    "Zero qty" to here.count { it.optInt("quantity") <= 0 }.toString()
                )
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { CompactSearch(search, "Search title, SKU, ISBN, language") { search = it } }
                    IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = Navy) }
                }
                BookFilterBar(here, filter, hideEmpty = true, quantity) { saved = it.save() }
            }
        }
        if (chosen != null) item { PlaceStockTools(session, chosen, run, submit) }
        if (filtered.isEmpty()) item { RoyalEmpty(Icons.Filled.Inventory, if (filter.count > 0) "No books match. Remove a filter to see more." else if (onlyPlace != null && search.isBlank()) "No books here yet. Tap Add stock." else "No stock for this filter") }
        items(filtered, key = { it.optString("location_id") + ":" + it.optString("book_id") }) { row ->
            val loc = locationById[row.optString("location_id")]
            val price = effectivePricePaise(row)
            val qty = row.optInt("quantity")
            RoyalCard(padding = 12, onClick = if (session.isSuperAdmin) ({ session.message = ""; changing = row }) else null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BookTile(row.optString("title"), row.optString("language"), 40.dp, dimmed = qty <= 0)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(row.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${loc?.optString("name").orEmpty().ifBlank { "?" }} • ${row.optString("language")}" + row.optString("sku").takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty(),
                            color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text("%,d".format(qty), color = if (qty > 0) Success else Danger, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text(if (price > 0) formatRupees(price) + (maxPricePaise(row).takeIf { it > 0 }?.let { " – " + formatRupees(it) } ?: "") else if (maxPricePaise(row) > 0) "No minimum – ${formatRupees(maxPricePaise(row))}" else "No price", color = if (price > 0) Muted2 else Danger, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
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
        Column(Modifier.fillMaxSize().background(Ivory)) {
            Column(Modifier.padding(horizontal = 14.dp)) { MoreBackRow(place.optString("name"), { open = null }) }
            AdminStockTab(session, run, submit, onRefresh, onlyPlace = place.optString("id"))
        }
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { CompactSearch(search, "Search stall") { search = it } }
                IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = Navy) }
            }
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
