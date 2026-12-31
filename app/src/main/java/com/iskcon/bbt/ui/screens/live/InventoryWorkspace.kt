package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Saffron
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

// ---------- Shared helpers ----------

data class BookOption(val id: String, val title: String, val language: String, val sku: String, val available: Int?)

data class LineDraft(val bookId: String, val title: String, val detail: String, val max: Int?, val qty: String)

private val IST = ZoneId.of("Asia/Kolkata")
private val TIME_FMT = DateTimeFormatter.ofPattern("dd MMM, HH:mm")

fun istTime(iso: String): String =
    runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(IST).format(TIME_FMT) }.getOrDefault(iso.take(16))

fun newRequestId(): String = UUID.randomUUID().toString()

fun bookOptionsFromCatalog(session: LiveSession, locationId: String? = null): List<BookOption> =
    session.books.map {
        BookOption(
            id = it.optString("id"),
            title = it.optString("title"),
            language = it.optString("language"),
            sku = it.optString("sku"),
            available = locationId?.let { loc -> session.stockAt(loc, it.optString("id")) }
        )
    }

fun bookOptionsFromStock(session: LiveSession, locationId: String): List<BookOption> =
    session.stock
        .filter { it.optString("location_id") == locationId && it.optInt("quantity") > 0 }
        .map {
            BookOption(
                id = it.optString("book_id"),
                title = it.optString("title"),
                language = it.optString("language"),
                sku = it.optString("sku"),
                available = it.optInt("quantity")
            )
        }
        .sortedBy { it.title }

/**
 * Converts drafts to [{bookId, <qtyKey>}]. Returns null (and sets session.message) when any line is invalid,
 * so nothing half-valid is ever submitted.
 */
fun linesToJson(session: LiveSession, lines: List<LineDraft>, qtyKey: String = "quantity", allowZero: Boolean = false): JSONArray? {
    if (lines.isEmpty()) {
        session.message = "Add at least one book"
        return null
    }
    val arr = JSONArray()
    for (l in lines) {
        val q = l.qty.trim().toIntOrNull()
        val min = if (allowZero) 0 else 1
        if (q == null || q < min || (l.max != null && q > l.max)) {
            session.message = "Invalid quantity for ${l.title}" + (l.max?.let { " (max $it)" } ?: "")
            return null
        }
        arr.put(JSONObject().put("bookId", l.bookId).put(qtyKey, q))
    }
    return arr
}

@Composable
fun SectionTitle(text: String) {
    Row(Modifier.padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(50)).background(Brush.verticalGradient(listOf(Gold, Saffron))))
        Text(text, style = MaterialTheme.typography.titleMedium, color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
fun Muted(text: String) {
    Text(text, color = Muted2, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun LocationChips(options: List<JSONObject>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { loc ->
            val id = loc.optString("id")
            AdminChip(loc.optString("name"), selected == id) { onSelect(id) }
        }
    }
}

/** Search the given books and build a list of lines with editable quantities. */
@Composable
fun BookLinePicker(
    options: List<BookOption>,
    lines: SnapshotStateList<LineDraft>,
    qtyLabel: String = "Qty",
    capToAvailable: Boolean = true,
    defaultQty: (BookOption) -> String = { "1" }
) {
    var search by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    OutlinedTextField(search, { search = it }, label = { Text("Add a book: title, SKU or language") }, singleLine = true, modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused })
    // Titles are suggested as soon as the field is tapped, before anything is typed.
    if (search.isNotBlank() || focused) {
        val q = search.trim().lowercase()
        val chosen = lines.map { it.bookId }.toSet()
        val matches = options.asSequence()
            .filter { it.id !in chosen }
            .filter { it.title.lowercase().contains(q) || it.sku.lowercase().contains(q) || it.language.lowercase().contains(q) }
            .take(8).toList()
        if (matches.isEmpty()) Muted("No matching books")
        matches.forEach { b ->
            Text(
                "+ ${b.title} • ${b.language}" + (b.available?.let { " • available $it" } ?: ""),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        lines.add(LineDraft(b.id, b.title, b.language, if (capToAvailable) b.available else null, defaultQty(b)))
                        search = ""
                    }
                    .padding(vertical = 6.dp),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
    lines.forEachIndexed { i, l ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(l.title, style = MaterialTheme.typography.bodyMedium)
                Muted(l.detail + (l.max?.let { " • max $it" } ?: ""))
            }
            OutlinedTextField(
                l.qty,
                { v -> lines[i] = l.copy(qty = v.filter(Char::isDigit).take(7)) },
                label = { Text(qtyLabel) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(96.dp)
            )
            TextButton(onClick = { lines.removeAt(i) }) { Text("✕") }
        }
    }
    if (lines.isNotEmpty()) Muted("${lines.size} titles • ${lines.sumOf { it.qty.toIntOrNull() ?: 0 }} units")
}

// ---------- Workspace ----------

/**
 * Inventory screens shared by the super admin (Stock tab) and the godown keeper shell.
 * The server enforces permissions; the UI only hides actions a role can never perform.
 */
@Composable
fun InventoryWorkspace(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    val sections = InventorySection.values().filter {
        // Stall-only staff never reach this screen; godown keepers get everything except stall-wide tools they can't use.
        if (it == InventorySection.Changes) session.isSuperAdmin
        else if (it == InventorySection.Stalls) session.locations.any { l -> l.optString("kind") == "stall" }
        else (it != InventorySection.Receive && it != InventorySection.Barcodes) || session.isSuperAdmin || session.isGodownKeeper
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            sections.forEach { s ->
                AdminChip(s.label, session.inventorySection == s) { session.inventorySection = s }
            }
        }
        // Back from any section returns to Stock first (then the shell takes over).
        androidx.activity.compose.BackHandler(enabled = session.inventorySection != InventorySection.Stock) { session.inventorySection = InventorySection.Stock }
        when (session.inventorySection) {
            InventorySection.Stock -> AdminStockTab(session = session, run = run, submit = submit, onRefresh = { run { refreshAll() } })
            InventorySection.Stalls -> StallsStockSection(session, run, submit) { run { refreshAll() } }
            InventorySection.Receive -> ReceiveSection(session, run, submit, refreshAll)
            InventorySection.Dispatch -> DispatchSection(session, run, submit, refreshAll)
            InventorySection.Challans -> ChallansSection(session, run, submit, refreshAll)
            InventorySection.Counts -> CountsSection(session, run, submit, refreshAll)
            InventorySection.Changes -> ChangesSection(session)
            InventorySection.Ledger -> LedgerSection(session, run)
            InventorySection.Barcodes -> BarcodesSection(session, run, submit, refreshAll)
        }
    }
}

@Composable
private fun ScrollColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) { content() }
}

@Composable
private fun ReceiveSection(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    val godowns = session.workLocations.filter { it.optString("kind") == "godown" }
    var godownId by remember { mutableStateOf(godowns.firstOrNull()?.optString("id").orEmpty()) }
    var supplier by remember { mutableStateOf("") }
    var invoice by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    val lines = remember { mutableStateListOf<LineDraft>() }
    var newBook by remember { mutableStateOf(false) }
    ScrollColumn {
        Text("Receive new stock", style = MaterialTheme.typography.headlineSmall)
        Muted("Books arriving at the godown from a supplier or BBT. Adds to godown stock.")
        if (godowns.isEmpty()) { Muted("No godown assigned to you."); return@ScrollColumn }
        LocationChips(godowns, godownId) { godownId = it }
        SupplierNameField(session, supplier) { supplier = it }
        OutlinedTextField(invoice, { invoice = it }, label = { Text("Invoice / DC number (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val options = remember(session.books, session.stock, godownId) { bookOptionsFromCatalog(session, godownId) }
        BookLinePicker(options, lines, capToAvailable = false)
        NewBookLink { newBook = true }
        if (newBook) NewBookFlow(session, onDismiss = { newBook = false }) { b ->
            lines.add(LineDraft(b.optString("id"), b.optString("title"), b.optString("language"), null, "1"))
            session.message = "New book added: ${b.optString("title")}. Set how many came."
            newBook = false
        }
        OutlinedTextField(notes, { notes = it }, label = { Text("Notes (optional)") }, modifier = Modifier.fillMaxWidth())
        Button(
            enabled = !session.busy && session.pending.isEmpty() && godownId.isNotEmpty() && lines.isNotEmpty(),
            onClick = {
                val arr = linesToJson(session, lines) ?: return@Button
                val body = JSONObject().put("requestId", newRequestId()).put("locationId", godownId)
                    .put("supplier", supplier.trim()).put("invoiceRef", invoice.trim()).put("notes", notes.trim()).put("lines", arr)
                run {
                    val r = submit("/receipts/batch", body)
                    session.message = "Receipt saved: ${r.optInt("lineCount")} titles, ${r.optInt("units")} units"
                    lines.clear(); supplier = ""; invoice = ""; notes = ""
                    refreshAll()
                }
            }
        ) { Text("Save receipt") }
    }
}

@Composable
private fun DispatchSection(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    val sources = session.workLocations.filter { session.isSuperAdmin || it.optString("kind") == "godown" }
    var sourceId by remember { mutableStateOf(sources.firstOrNull { it.optString("kind") == "godown" }?.optString("id").orEmpty()) }
    val sourceKind = session.directory.firstOrNull { it.optString("id") == sourceId }?.optString("kind")
        ?: session.locations.firstOrNull { it.optString("id") == sourceId }?.optString("kind")
    val destinations = session.directory.filter {
        val id = it.optString("id")
        id != sourceId && when (sourceKind) {
            "godown" -> it.optString("kind") == "stall"
            "stall" -> it.optString("kind") == "godown" || session.isSuperAdmin
            else -> false
        }
    }
    var destinationId by remember(sourceId) { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    val lines = remember(sourceId) { mutableStateListOf<LineDraft>() }
    ScrollColumn {
        Text("Dispatch challan", style = MaterialTheme.typography.headlineSmall)
        Muted("Moves books out of the source now; the destination confirms receipt.")
        SectionTitle("From")
        if (sources.isEmpty()) { Muted("No source location available."); return@ScrollColumn }
        LocationChips(sources, sourceId) { sourceId = it }
        SectionTitle("To")
        if (destinations.isEmpty()) Muted("Select a source first.") else LocationChips(destinations, destinationId) { destinationId = it }
        if (sourceId.isNotEmpty()) BookLinePicker(bookOptionsFromStock(session, sourceId), lines)
        OutlinedTextField(notes, { notes = it }, label = { Text("Notes / vehicle (optional)") }, modifier = Modifier.fillMaxWidth())
        Button(
            enabled = !session.busy && session.pending.isEmpty() && destinationId.isNotEmpty() && lines.isNotEmpty(),
            onClick = {
                val arr = linesToJson(session, lines) ?: return@Button
                val body = JSONObject().put("requestId", newRequestId()).put("sourceId", sourceId)
                    .put("destinationId", destinationId).put("notes", notes.trim()).put("lines", arr)
                run {
                    val r = submit("/transfers/batch", body)
                    session.message = "Challan #${r.optLong("challanNo")} created (${r.optString("kind")}) → ${session.locationName(destinationId)}"
                    lines.clear(); notes = ""; destinationId = ""
                    refreshAll()
                }
            }
        ) { Text("Create challan") }
    }
}

/** Groups /transfers rows (one per line) into challans. */
fun groupChallans(rows: List<JSONObject>): List<Pair<JSONObject, List<JSONObject>>> =
    rows.groupBy { it.optString("id") }.values.map { it.first() to it }
        .sortedByDescending { it.first.optString("created_at") }

fun pendingQty(line: JSONObject): Int =
    line.optInt("dispatched") - line.optInt("received") - line.optInt("restored")

@Composable
fun ChallanCard(
    session: LiveSession,
    header: JSONObject,
    lines: List<JSONObject>,
    canReceive: Boolean,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    val id = header.optString("id")
    val open = header.isNull("closed_at")
    val pending = lines.sumOf { pendingQty(it) }
    var closing by remember(id) { mutableStateOf(false) }
    var closeNotes by remember(id) { mutableStateOf("") }
    var restore by remember(id) { mutableStateOf(false) }
    // bookId -> quantity that actually arrived, entered when reporting a shortage
    val arrived = remember(id) { mutableStateMapOf<String, String>() }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val no = header.optLong("challan_no")
            Text(
                (if (no > 0) "Challan #$no" else "Transfer") + " • " + header.optString("kind", "dispatch"),
                style = MaterialTheme.typography.titleSmall
            )
            Text("${header.optString("source_name")} → ${header.optString("destination_name")}", style = MaterialTheme.typography.bodyMedium)
            Muted(istTime(header.optString("created_at")) + if (open) " • $pending pending" else " • closed")
            if (header.optString("notes").let { it.isNotBlank() && it != "null" }) Muted("Notes: ${header.optString("notes")}")
            if (!open && header.optString("close_notes").let { it.isNotBlank() && it != "null" }) Muted("Closed: ${header.optString("close_notes")}")
            HorizontalDivider()
            lines.forEach { l ->
                val p = pendingQty(l)
                Text(
                    "${l.optString("title")} — ${l.optInt("received")}/${l.optInt("dispatched")}" +
                        (if (l.optInt("restored") > 0) " (restored ${l.optInt("restored")})" else "") +
                        (if (open && p > 0) " • pending $p" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (open && p > 0) Danger else MaterialTheme.colorScheme.onSurface
                )
            }
            if (open && canReceive) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !session.busy && session.pending.isEmpty() && pending > 0,
                        onClick = {
                            run {
                                submit("/transfers/receive-all", JSONObject().put("requestId", newRequestId()).put("transferId", id))
                                session.message = "Challan received in full"
                                refreshAll()
                            }
                        }
                    ) { Text("Receive all") }
                    OutlinedButton(enabled = !session.busy, onClick = { closing = !closing }) { Text(if (closing) "Cancel" else "Report shortage") }
                }
            }
            if (open && closing) {
                Muted("Enter what actually arrived for each title. Anything not received is recorded as short.")
                lines.filter { pendingQty(it) > 0 }.forEach { l ->
                    val bookId = l.optString("book_id")
                    OutlinedTextField(
                        arrived[bookId] ?: "",
                        { v -> arrived[bookId] = v.filter(Char::isDigit).take(7) },
                        label = { Text("${l.optString("title")} — arrived (of ${pendingQty(l)})") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(closeNotes, { closeNotes = it }, label = { Text("What happened? (required)") }, modifier = Modifier.fillMaxWidth())
                if (session.isSuperAdmin) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(restore, { restore = it })
                        Text("Books never left the source — restore shortfall to source", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Button(
                    enabled = !session.busy && session.pending.isEmpty() && closeNotes.isNotBlank(),
                    onClick = {
                        val receipts = mutableListOf<Pair<String, Int>>()
                        for (l in lines.filter { pendingQty(it) > 0 }) {
                            val raw = arrived[l.optString("book_id")].orEmpty()
                            val q = if (raw.isBlank()) 0 else raw.toIntOrNull() ?: -1
                            if (q < 0 || q > pendingQty(l)) {
                                session.message = "Invalid arrived quantity for ${l.optString("title")}"
                                return@Button
                            }
                            if (q > 0) receipts += l.optString("book_id") to q
                        }
                        val body = JSONObject().put("requestId", newRequestId()).put("transferId", id).put("notes", closeNotes.trim())
                        if (restore) body.put("restoreToSource", true)
                        run {
                            for ((bookId, q) in receipts) {
                                submit("/transfers/receive", JSONObject().put("requestId", newRequestId()).put("transferId", id).put("bookId", bookId).put("quantity", q))
                            }
                            if (receipts.sumOf { it.second } == pending) {
                                // Everything arrived after all; the server closed the challan on the last receipt.
                                session.message = "Challan received in full"
                            } else {
                                val r = submit("/transfers/close", body)
                                val short = r.optJSONArray("shortLines")?.length() ?: 0
                                session.message = "Challan closed" + if (short > 0) " with $short short line(s)" else ""
                            }
                            closing = false
                            refreshAll()
                        }
                    }
                ) { Text("Close challan") }
            }
        }
    }
}

@Composable
private fun ChallansSection(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var openOnly by remember { mutableStateOf(true) }
    val myLocations = session.locations.map { it.optString("id") }.toSet()
    val challans = groupChallans(session.transfers).filter { !openOnly || it.first.isNull("closed_at") }
    ScrollColumn {
        Text("Challans", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = openOnly, onClick = { openOnly = true }, label = { Text("Open") })
            FilterChip(selected = !openOnly, onClick = { openOnly = false }, label = { Text("All") })
            TextButton(onClick = { run { refreshAll() } }) { Text("Refresh") }
        }
        if (challans.isEmpty()) Muted(if (openOnly) "No open challans" else "No challans yet")
        challans.take(100).forEach { (header, lines) ->
            val canReceive = session.isSuperAdmin || header.optString("destination_id") in myLocations
            ChallanCard(session, header, lines, canReceive, run, submit, refreshAll)
        }
    }
}

@Composable
private fun CountsSection(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    val countable = session.workLocations.filter { session.isSuperAdmin || it.optString("kind") == "godown" }
    var startLocation by remember { mutableStateOf("") }
    var startNotes by remember { mutableStateOf("") }
    val loadCounts: suspend () -> Unit = { session.stockCounts = rows(request("/stock-counts", session.token)) }
    val openCount: (String) -> Unit = { id -> run { session.countDetail = JSONObject(request("/stock-counts/$id", session.token)) } }
    LaunchedEffect(Unit) { run { loadCounts() } }

    val detail = session.countDetail
    if (detail != null) {
        CountDetail(session, detail, run, submit, refreshAll, loadCounts, onBack = { session.countDetail = null })
        return
    }
    ScrollColumn {
        Text("Stock counts", style = MaterialTheme.typography.headlineSmall)
        Muted("Count shelves, enter quantities, then the admin approves. Only differences are posted, so selling can continue during a count.")
        SectionTitle("Start a count")
        LocationChips(countable, startLocation) { startLocation = it }
        OutlinedTextField(startNotes, { startNotes = it }, label = { Text("Notes (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(
            enabled = !session.busy && session.pending.isEmpty() && startLocation.isNotEmpty(),
            onClick = {
                run {
                    val r = submit("/stock-counts", JSONObject().put("requestId", newRequestId()).put("locationId", startLocation).put("notes", startNotes.trim()))
                    startNotes = ""
                    loadCounts()
                    session.countDetail = JSONObject(request("/stock-counts/${r.optString("id")}", session.token))
                }
            }
        ) { Text("Start count") }
        SectionTitle("Counts")
        if (session.stockCounts.isEmpty()) Muted("No counts yet")
        session.stockCounts.forEach { k ->
            Card(Modifier.fillMaxWidth().clickable { openCount(k.optString("id")) }) {
                Column(Modifier.padding(12.dp)) {
                    Text("${k.optString("location_name")} • ${k.optString("status")}", style = MaterialTheme.typography.titleSmall)
                    Muted("${istTime(k.optString("created_at"))} • ${k.optInt("lines_counted")} counted • ${k.optInt("lines_with_difference")} with difference")
                }
            }
        }
    }
}

@Composable
private fun CountDetail(
    session: LiveSession,
    detail: JSONObject,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    loadCounts: suspend () -> Unit,
    onBack: () -> Unit
) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    val countId = detail.optString("id")
    val locationId = detail.optString("location_id")
    val open = detail.optString("status") == "open"
    val lines = remember(countId) { mutableStateListOf<LineDraft>() }
    val reload: suspend () -> Unit = { session.countDetail = JSONObject(request("/stock-counts/$countId", session.token)) }
    val counted = detail.optJSONArray("lines")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
    ScrollColumn {
        TextButton(onClick = onBack) { Text("← All counts") }
        Text("Count • ${detail.optString("location_name")}", style = MaterialTheme.typography.headlineSmall)
        Muted("${detail.optString("status")} • started ${istTime(detail.optString("created_at"))}")
        if (open) {
            SectionTitle("Enter counted quantities")
            Muted("Shelf count for each title. Re-entering a title replaces its earlier count.")
            BookLinePicker(
                bookOptionsFromCatalog(session, locationId), lines,
                qtyLabel = "Counted", capToAvailable = false, defaultQty = { "" }
            )
            Button(
                enabled = !session.busy && session.pending.isEmpty() && lines.isNotEmpty(),
                onClick = {
                    val arr = linesToJson(session, lines, qtyKey = "countedQty", allowZero = true) ?: return@Button
                    run {
                        submit("/stock-counts/lines", JSONObject().put("requestId", newRequestId()).put("countId", countId).put("lines", arr))
                        lines.clear()
                        session.message = "Counts saved"
                        reload()
                    }
                }
            ) { Text("Save counted lines") }
        }
        SectionTitle("Counted so far (${counted.size})")
        if (counted.isEmpty()) Muted("Nothing counted yet")
        counted.forEach { l ->
            val diff = l.optInt("difference")
            Text(
                "${l.optString("title")} — system ${l.optInt("system_qty")}, counted ${l.optInt("counted_qty")}" +
                    if (diff != 0) " (${if (diff > 0) "+" else ""}$diff)" else "",
                style = MaterialTheme.typography.bodySmall,
                color = when { diff < 0 -> Danger; diff > 0 -> Success; else -> MaterialTheme.colorScheme.onSurface }
            )
        }
        if (open) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (session.isSuperAdmin) {
                    Button(
                        enabled = !session.busy && session.pending.isEmpty() && counted.isNotEmpty(),
                        onClick = {
                            run {
                                val r = submit("/stock-counts/approve", JSONObject().put("requestId", newRequestId()).put("countId", countId))
                                session.message = "Count approved: ${r.optInt("adjustedLines")} lines adjusted, net ${r.optInt("netDelta")}"
                                refreshAll(); loadCounts(); reload()
                            }
                        }
                    ) { Text("Approve & post") }
                }
                OutlinedButton(
                    enabled = !session.busy && session.pending.isEmpty(),
                    onClick = {
                        run {
                            submit("/stock-counts/cancel", JSONObject().put("requestId", newRequestId()).put("countId", countId))
                            session.message = "Count cancelled"
                            loadCounts(); reload()
                        }
                    }
                ) { Text("Cancel count") }
            }
            if (!session.isSuperAdmin) Muted("The admin approves the count to post differences.")
        }
    }
}

@Composable
private fun LedgerSection(session: LiveSession, run: (suspend () -> Unit) -> Unit) {
    var locationId by remember { mutableStateOf(session.workLocations.firstOrNull()?.optString("id").orEmpty()) }
    var book by remember { mutableStateOf<BookOption?>(null) }
    val picker = remember { mutableStateListOf<LineDraft>() }
    // Reuse the picker for single selection: the first picked line becomes the book.
    LaunchedEffect(picker.size) {
        picker.firstOrNull()?.let { l ->
            book = BookOption(l.bookId, l.title, l.detail, "", null)
            picker.clear()
            session.ledger = null
        }
    }
    ScrollColumn {
        Text("Stock history", style = MaterialTheme.typography.headlineSmall)
        LocationChips(session.workLocations, locationId) { locationId = it; session.ledger = null }
        BookLinePicker(bookOptionsFromCatalog(session, locationId.ifEmpty { null }), picker, capToAvailable = false)
        book?.let { b ->
            Text("${b.title} • ${b.language}", style = MaterialTheme.typography.titleSmall)
            Button(enabled = !session.busy && locationId.isNotEmpty(), onClick = {
                run { session.ledger = JSONObject(request(queryPath("/ledger", mapOf("locationId" to locationId, "bookId" to b.id)), session.token)) }
            }) { Text("Show history") }
        }
        session.ledger?.let { l ->
            Text("Current quantity: ${l.optInt("currentQty")}", style = MaterialTheme.typography.titleSmall)
            val opening = l.optInt("unrecordedOpening")
            if (opening != 0) Muted("Includes $opening units of opening stock loaded before history tracking began.")
            val moves = l.optJSONArray("movements")
            if (moves == null || moves.length() == 0) Muted("No movements recorded")
            for (i in 0 until (moves?.length() ?: 0)) {
                val m = moves!!.getJSONObject(i)
                val d = m.optInt("delta")
                Text(
                    "${istTime(m.optString("created_at"))} • ${m.optString("kind").replace('_', ' ')} " +
                        "${if (d > 0) "+" else ""}$d → ${m.optInt("balance")} • ${m.optString("actor")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (d < 0) Danger else Success
                )
            }
        }
    }
}
