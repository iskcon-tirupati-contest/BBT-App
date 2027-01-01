package com.iskcon.bbt.ui.screens.live

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/*
 * The super admin changes stock by hand: add books to a stall, set a quantity, clear a place. Every change is kept with
 * who did it, from what, to what (POST /adjustments, shown in Changes).
 */

private fun JSONObject.word(k: String): String = optString(k).takeIf { it.isNotBlank() && it != "null" }.orEmpty()

private suspend fun saveChange(session: LiveSession, submit: suspend (String, JSONObject) -> JSONObject, body: JSONObject): JSONObject {
    val r = submit("/adjustments", body.put("requestId", newRequestId()))
    session.stock = rows(request("/stock", session.token)) // the rest of the app data is not touched by this
    return r
}

/** Shown above a stall's list only when it has books waiting to be packed after its last close. */
@Composable
internal fun RestockCard(session: LiveSession, pack: List<JSONObject>) {
    RoyalCard(onClick = { session.showRestock = true; session.adminTab = AdminTab.Shifts }, padding = 12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Restock for the next day", color = Navy, fontWeight = FontWeight.Bold)
                Muted("${pack.sumOf { r -> r.optJSONArray("lines").toObjectList().sumOf { it.optInt("sold") } }} books were sold here. Tap to check and send the same books.")
            }
            IconPill(Icons.Filled.Inventory2, "Pack") { session.showRestock = true; session.adminTab = AdminTab.Shifts }
        }
    }
}

@Composable
internal fun AddStockDialog(session: LiveSession, place: JSONObject, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, onClose: () -> Unit) {
    val id = place.optString("id")
    val sources = session.workLocations.filter { it.optString("kind") == "godown" && it.optString("id") != id }
    var from by remember { mutableStateOf(if (place.optString("kind") == "stall") sources.firstOrNull()?.optString("id").orEmpty() else "") }
    val lines = remember { mutableStateListOf<LineDraft>() }
    val options = remember(from, session.stock, session.books) {
        if (from.isEmpty()) bookOptionsFromCatalog(session, id) else bookOptionsFromStock(session, from)
    }
    RoyalDialog("Add stock", place.optString("name"), onClose, "Add ${lines.sumOf { it.qty.toIntOrNull() ?: 0 }} books",
        confirmEnabled = lines.isNotEmpty() && !session.busy, onConfirm = {
            val arr = linesToJson(session, lines, "delta") ?: return@RoyalDialog
            run {
                saveChange(session, submit, JSONObject().put("locationId", id).put("reason", if (from.isEmpty()) "found" else "correction")
                    .put("notes", if (from.isEmpty()) "Stock added" else "Stock added from ${session.locationName(from)}").put("lines", arr)
                    .apply { if (from.isNotEmpty()) put("counterpartId", from) })
                session.message = "Stock added to ${place.optString("name")}"
                onClose()
            }
        }) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Where do the books come from?", color = Navy, fontWeight = FontWeight.SemiBold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sources.forEach { g -> AdminChip(g.optString("name"), from == g.optString("id")) { from = g.optString("id"); lines.clear() } }
                AdminChip("Not from a godown", from.isEmpty()) { from = ""; lines.clear() }
            }
            Muted(if (from.isEmpty()) "Only this place gets more books." else "They are taken off ${session.locationName(from)}.")
            BookLinePicker(options, lines)
            if (session.message.isNotEmpty()) Text(session.message, color = Danger, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun ClearDialog(session: LiveSession, place: JSONObject, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, onClose: () -> Unit) {
    val id = place.optString("id")
    val here = session.stock.filter { it.optString("location_id") == id && it.optInt("quantity") > 0 }
    val godowns = session.workLocations.filter { it.optString("kind") == "godown" && it.optString("id") != id }
    var to by remember { mutableStateOf(godowns.firstOrNull()?.optString("id").orEmpty()) }
    RoyalDialog("Clear all stock", place.optString("name"), onClose, "Clear all", confirmEnabled = here.isNotEmpty() && !session.busy, onConfirm = {
        run {
            val r = saveChange(session, submit, JSONObject().put("locationId", id).put("clear", true).put("reason", "correction")
                .put("notes", if (to.isEmpty()) "All stock cleared" else "All stock sent back to ${session.locationName(to)}").apply { if (to.isNotEmpty()) put("counterpartId", to) })
            session.message = "${place.optString("name")} is empty now: ${-r.optInt("netDelta")} books, ${r.optInt("lineCount")} titles"
            onClose()
        }
    }) {
        if (here.isEmpty()) Text("There is no stock here.", color = Muted2)
        else {
            Text("${here.sumOf { it.optInt("quantity") }} books of ${here.size} titles become 0 here.", color = Navy, fontWeight = FontWeight.SemiBold)
            godowns.forEach { g -> RoyalToggle("Put them back in ${g.optString("name")}", to == g.optString("id")) { to = g.optString("id") } }
            RoyalToggle("Only make it 0 (the books are not here)", to.isEmpty()) { to = "" }
            Muted("The history keeps what was here.")
        }
    }
}

/** One book at one place: its quantity here, its place on the Sell screen, its cover, and its price (the same everywhere). */
@Composable
internal fun QuantityDialog(session: LiveSession, row: JSONObject, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, onClose: () -> Unit) {
    var now by remember { mutableStateOf(row.optInt("quantity")) }
    val placeId = row.optString("location_id")
    val bookId = row.optString("book_id")
    var qty by remember { mutableStateOf(now.toString()) }
    var why by remember { mutableStateOf("correction") }
    var note by remember { mutableStateOf("") }
    val oldMin = effectivePricePaise(row).coerceAtLeast(0)
    val oldMax = maxPricePaise(row)
    var minText by remember { mutableStateOf(paiseToRupeesText(oldMin)) }
    var maxText by remember { mutableStateOf(paiseToRupeesText(oldMax)) }
    val min = if (minText.isBlank()) 0 else rupeesToPaise(minText) ?: -1
    val max = if (maxText.isBlank()) 0 else rupeesToPaise(maxText) ?: -1
    val new = qty.toIntOrNull()
    val priceChanged = min != oldMin || max != oldMax
    val priceProblem = when {
        !priceChanged -> null
        min < 0 || (min == 0 && oldMin > 0) -> "Type the minimum price"
        max < 0 || (max > 0 && max <= min) -> "The maximum price must be more than the minimum price"
        else -> null
    }
    RoyalDialog(session.locationName(placeId), row.optString("title"), onClose, "Save", confirmEnabled = new != null && (new != now || priceChanged) && priceProblem == null && !session.busy, onConfirm = {
        run {
            val said = mutableListOf<String>()
            if (new != null && new != now) {
                saveChange(session, submit, JSONObject().put("locationId", placeId).put("reason", why).put("notes", note.trim().ifBlank { "Quantity changed" })
                    .put("lines", JSONArray().put(JSONObject().put("bookId", bookId).put("to", new).put("seen", now))))
                said += "$now → $new"
                now = new
            }
            if (priceChanged) {
                if (min != oldMin) submit("/books/price", JSONObject().put("requestId", newRequestId()).put("bookId", bookId).put("pricePaise", min))
                if (max != oldMax) submit("/books/offer-setup", JSONObject().put("requestId", newRequestId()).put("bookId", bookId).put("maxPricePaise", if (max > 0) max else JSONObject.NULL))
                said += "price ${if (min > 0) formatRupees(min) else "no minimum"}${if (max > 0) " to ${formatRupees(max)}" else ""} at every stall"
                session.stock = rows(request("/stock", session.token))
                session.books = rows(request("/books", session.token))
            }
            onClose()
            session.message = "${row.optString("title")}: ${said.joinToString(", ")}"
        }
    }) {
        Muted("Now $now books")
        RoyalField(qty, { v -> qty = v.filter(Char::isDigit).take(6) }, "New quantity", keyboard = KeyboardType.Number)
        if (new != null && new != now) {
            Text(if (new > now) "+${new - now} books" else "${new - now} books", color = if (new > now) Success else Danger, fontWeight = FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                REASONS.forEach { (k, l) -> AdminChip(l, why == k) { why = k } }
            }
            RoyalField(note, { note = it }, "Note (optional)")
        }
        if (session.workLocations.any { it.optString("id") == placeId && it.optString("kind") == "stall" }) SellScreenBlock(session, row, run)
        Text("Price at every stall", color = Navy, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) { RoyalField(minText, { minText = it.take(9) }, "Minimum (₹)", keyboard = KeyboardType.Decimal) }
            Column(Modifier.weight(1f)) { RoyalField(maxText, { maxText = it.take(9) }, "Maximum (₹)", keyboard = KeyboardType.Decimal) }
        }
        Muted(priceProblem ?: if (min == 0) "Sellers cannot sell it until the minimum price is set." else "A book has one price. A change here is for all stalls, from today.")
        if (session.message.isNotEmpty()) Text(session.message, color = Danger, style = MaterialTheme.typography.bodySmall)
    }
}

/** How sellers see this book: kept on top at this stall or in the order of sales, and its cover photo. Saved at once. */
@Composable
private fun SellScreenBlock(session: LiveSession, row: JSONObject, run: (suspend () -> Unit) -> Unit) {
    val bookId = row.optString("book_id")
    val place = session.locationName(row.optString("location_id"))
    var pinned by remember { mutableStateOf(row.optBoolean("pinned")) }
    var coverId by remember { mutableStateOf(row.word("cover_id")) }
    var coverMenu by remember { mutableStateOf(false) }
    suspend fun reload() { session.stock = rows(request("/stock", session.token)) }
    fun pin(on: Boolean) = run {
        request("/stalls/pin", session.token, JSONObject().put("requestId", newRequestId()).put("locationId", row.optString("location_id")).put("bookId", bookId).put("pinned", on))
        pinned = on
        reload()
    }
    fun upload(b: Bitmap?) = run {
        val body = JSONObject().put("requestId", newRequestId()).put("bookId", bookId)
        body.put("photo", if (b == null) JSONObject.NULL else withContext(Dispatchers.Default) { coverToBase64(b) })
        coverId = JSONObject(request("/books/cover", session.token, body)).word("coverId")
        if (b != null && coverId.isNotEmpty()) cacheCover(coverId, b)
        reload()
        session.books = rows(request("/books", session.token))
    }
    val picker = rememberCoverPicker(onPicked = { upload(it) }, onError = { session.message = it })
    Text("On the Sell screen of $place", color = Navy, fontWeight = FontWeight.SemiBold)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        BookCover(row.optString("title"), row.optString("language"), 92.dp, dimmed = false, image = rememberCover(coverId, session.token), badge = true, modifier = Modifier.clickable(enabled = !session.busy) { coverMenu = true })
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().clickable(enabled = !session.busy) { pin(!pinned) }, verticalAlignment = Alignment.CenterVertically) {
                Text("Keep on top", color = Navy, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Switch(checked = pinned, onCheckedChange = { pin(it) }, enabled = !session.busy)
            }
            Muted(if (pinned) "Sellers see it first, before the best sellers." else "Its place comes from this stall's sales, worked out every night.")
        }
    }
    if (coverMenu) CoverPickerDialog(hasCover = coverId.isNotEmpty(), picker = picker, onDismiss = { coverMenu = false }, onRemove = { upload(null) })
}

private val REASONS = listOf("correction" to "Correction", "damaged" to "Damaged", "lost" to "Lost", "found" to "Found", "other" to "Other")

/** Who changed what, from what, to what. */
@Composable
internal fun ChangesSection(session: LiveSession) {
    var list by remember { mutableStateOf<List<JSONObject>?>(null) }
    var error by remember { mutableStateOf("") }
    val place = session.changesPlace
    LaunchedEffect(place, session.stock) {
        error = ""
        runCatching { rows(request(queryPath("/adjustments", mapOf("locationId" to place)), session.token)) }.onSuccess { list = it }.onFailure { error = it.message ?: "Could not load" }
    }
    val all = listOf(JSONObject().put("id", "").put("name", "All places")) + session.workLocations
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { LocationChips(all, place) { session.changesPlace = it } }
        if (error.isNotEmpty()) item { Text(error, color = Danger) }
        list?.let { l ->
            if (l.isEmpty()) item { RoyalEmpty(Icons.Filled.History, "No quantity was changed by hand yet") }
            items(l, key = { it.optString("id") }) { j -> ChangeCard(j) }
        }
    }
}

@Composable
private fun ChangeCard(j: JSONObject) {
    var open by remember { mutableStateOf(false) }
    val lines = j.optJSONArray("lines").toObjectList()
    val shown = if (open) lines else lines.take(3)
    RoyalCard(onClick = { open = !open }, padding = 12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(j.optString("location_name") + j.word("counterpart_name").let { if (it.isEmpty()) "" else " ⇄ $it" }, color = Navy, fontWeight = FontWeight.Bold)
                Muted("${j.optString("created_by_name")} • ${istTime(j.optString("created_at"))}")
            }
            val net = lines.sumOf { it.optInt("delta") }
            Text(if (net > 0) "+$net" else "$net", color = if (net >= 0) Success else Danger, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        }
        Muted(listOf(REASONS.firstOrNull { it.first == j.optString("reason") }?.second.orEmpty(), j.word("notes")).filter { it.isNotEmpty() }.joinToString(": "))
        shown.forEach { l ->
            val d = l.optInt("delta")
            KeyValue("${l.optString("title")} (${l.word("language")})", if (l.isNull("from")) (if (d > 0) "+$d" else "$d") else "${l.optInt("from")} → ${l.optInt("to")}", if (d >= 0) Success else Danger)
        }
        if (lines.size > 3) Muted(if (open) "Tap to close" else "and ${lines.size - 3} more titles. Tap to see all")
    }
}

/** Supplier name with suggestions from the suppliers we know and names used before. A new name is fine too. */
@Composable
internal fun SupplierNameField(session: LiveSession, value: String, onChange: (String) -> Unit) {
    var names by remember { mutableStateOf(emptyList<String>()) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { JSONArray(request("/suppliers/names", session.token)) }.onSuccess { a -> names = (0 until a.length()).map { a.getString(it) } } }
    Column {
        RoyalField(value, onChange, "Supplier (optional)", Modifier.onFocusChanged { focused = it.isFocused })
        val q = value.trim()
        val hits = names.filter { it.contains(q, ignoreCase = true) }.sortedBy { !it.startsWith(q, ignoreCase = true) }.take(5)
        if (focused && hits.none { it == q }) hits.forEach { n ->
            Text(n, color = Navy, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth().clickable { onChange(n) }.padding(horizontal = 12.dp, vertical = 9.dp))
        }
    }
}

/** Adds a new title from wherever books are picked. [onCreated] gets the book ({id, title, language, sku}). */
@Composable
internal fun NewBookFlow(session: LiveSession, onDismiss: () -> Unit, onCreated: (JSONObject) -> Unit) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val languages = remember(session.books) { session.books.map { it.optString("language") }.filter { it.isNotBlank() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    AddBookDialog(languages, onDismiss = { if (!busy) onDismiss() }, askPrice = session.isSuperAdmin, problem = error) { title, lang, paise, barcode, cover ->
        if (busy) return@AddBookDialog
        busy = true; error = null
        scope.launch {
            try {
                val body = JSONObject().put("requestId", newRequestId()).put("title", title).put("language", lang).put("sku", newSku())
                if (paise != null && paise > 0) body.put("pricePaise", paise)
                if (barcode.isNotBlank()) body.put("barcode", barcode)
                val book = JSONObject(request("/books/create", session.token, body)).getJSONObject("book")
                if (cover != null && session.isSuperAdmin) runCatching {
                    val b64 = withContext(Dispatchers.Default) { coverToBase64(cover) }
                    request("/books/cover", session.token, JSONObject().put("requestId", newRequestId()).put("bookId", book.optString("id")).put("photo", b64))
                }
                runCatching { session.books = rows(request("/books", session.token)) }
                onCreated(book)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { error = e.message ?: "Could not add the book" }
            busy = false
        }
    }
}

@Composable
internal fun NewBookLink(onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text("+ New book (not in the list)", color = Navy, fontWeight = FontWeight.Bold) }
}
