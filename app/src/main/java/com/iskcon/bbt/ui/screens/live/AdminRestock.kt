package com.iskcon.bbt.ui.screens.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONArray
import org.json.JSONObject

/*
 * Restock (inside Allocate): each stall that closed a shift, with the books it sold ready to pack for the next day,
 * tickets raised by sellers, and what was packed lately.
 */

internal fun LiveSession.restockList(key: String): List<JSONObject> = restock?.optJSONArray(key).toObjectList()
internal val LiveSession.openTickets: List<JSONObject> get() = restockList("tickets").filter { it.optString("status") == "open" }

private fun soldUnits(r: JSONObject): Int = r.optJSONArray("lines").toObjectList().sumOf { it.optInt("sold") }
private fun JSONObject.words(key: String): String = optString(key).takeIf { it.isNotBlank() && it != "null" }.orEmpty()

@Composable
internal fun RestockBoard(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onPack: (String) -> Unit
) {
    val pending = session.restockList("pending")
    val tickets = session.restockList("tickets")
    val open = tickets.filter { it.optString("status") == "open" }
    val packed = session.restockList("packed")
    var resolving by remember { mutableStateOf<JSONObject?>(null) }
    var showSolved by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MoreHero(
            "Pack for the next day", pending.size.toLong(), if (pending.size == 1) "stall waiting" else "stalls waiting", Modifier.staggerIn(0),
            figures = listOf(HeroFigure(pending.sumOf { soldUnits(it) }.toLong(), "books sold"), HeroFigure(open.size.toLong(), if (open.size == 1) "ticket" else "tickets"))
        )
        if (pending.isEmpty()) RoyalEmpty(Icons.Filled.Inventory2, if (session.restock == null) "Could not load. Tap refresh above." else "Nothing to pack. A stall appears here when its shift closes.")
        pending.forEachIndexed { i, r ->
            RoyalCard(Modifier.staggerIn(i + 1), onClick = { onPack(r.optString("id")) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(RoyalGold), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Inventory2, contentDescription = null, tint = NavyDeep) }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(r.optString("locationName"), color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Muted("${prettyDate(r.optString("businessDate"))} • sold ${soldUnits(r)} books, ${r.optJSONArray("lines")?.length() ?: 0} titles")
                        if (r.optBoolean("stallClosed")) RoyalTag("Stall closed", Success) else RoyalTag("Another shift still to close", AmberInk)
                    }
                    GoldPill("Pack") { onPack(r.optString("id")) }
                }
            }
        }

        if (tickets.isNotEmpty()) {
            SectionHeader("Tickets from stalls", action = if (showSolved) "Open only" else "Show solved") { showSolved = !showSolved }
            val shown = if (showSolved) tickets else open
            if (shown.isEmpty()) Muted("No open tickets")
            shown.forEach { k -> TicketCard(k) { resolving = k } }
        }

        if (packed.isNotEmpty()) {
            SectionHeader("Packed lately")
            packed.take(12).forEach { p ->
                RoyalCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${p.optString("locationName")} • ${p.optInt("units")} books", color = Navy, fontWeight = FontWeight.SemiBold)
                            Muted("Pack #${p.optLong("challanNo")} • ${istTime(p.optString("packedAt"))}")
                        }
                        when (p.optString("status")) {
                            "ticket" -> RoyalTag("Ticket open", Danger)
                            "waiting" -> RoyalTag("Seller to check", AmberInk)
                            else -> RoyalTag("Checked", Success)
                        }
                    }
                }
            }
        }
    }

    resolving?.let { k -> ResolveDialog(k, session.busy, { resolving = null }) { how, note ->
        resolving = null
        val body = JSONObject().put("requestId", newRequestId()).put("ticketId", k.optString("id")).put("resolution", how)
        if (note.isNotBlank()) body.put("note", note.trim())
        run {
            submit("/stock-tickets/resolve", body)
            session.message = "Ticket solved for ${k.optString("locationName")}"
            refreshAll()
        }
    } }
}

@Composable
private fun TicketLines(k: JSONObject) {
    k.optJSONArray("lines").toObjectList().forEach { l ->
        val what = listOfNotNull(l.optInt("missing").takeIf { it > 0 }?.let { "$it missing" }, l.optInt("damaged").takeIf { it > 0 }?.let { "$it damaged" }).joinToString(", ")
        KeyValue("${l.optString("title")} (${l.optString("language")})", what, Danger)
    }
    k.words("note").takeIf { it.isNotEmpty() }?.let { Muted("\"$it\"") }
}

@Composable
private fun TicketCard(k: JSONObject, onResolve: () -> Unit) {
    val open = k.optString("status") == "open"
    RoyalCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(k.optString("locationName"), color = Navy, fontWeight = FontWeight.Bold)
                    Muted("Pack #${k.optLong("challanNo")} • ${k.optString("raisedBy")} • ${istTime(k.optString("createdAt"))}")
                }
                if (open) GoldPill("Solve", onClick = onResolve) else RoyalTag("Solved", Success)
            }
            TicketLines(k)
            if (!open) Muted(
                when (k.optString("resolution")) { "godown" -> "Missing books were in the godown"; "stall" -> "Missing books were at the stall"; else -> "Written off" } +
                    k.words("resolveNote").let { if (it.isEmpty()) "" else ". $it" }
            )
        }
    }
}

@Composable
private fun ResolveDialog(k: JSONObject, busy: Boolean, onDismiss: () -> Unit, onResolve: (String, String) -> Unit) {
    val missing = k.optJSONArray("lines").toObjectList().sumOf { it.optInt("missing") }
    val damaged = k.optJSONArray("lines").toObjectList().sumOf { it.optInt("damaged") }
    var how by remember { mutableStateOf(if (missing > 0) "" else "lost") }
    var note by remember { mutableStateOf("") }
    RoyalDialog("Pack #${k.optLong("challanNo")}", k.optString("locationName"), onDismiss, "Solve", confirmEnabled = how.isNotEmpty() && !busy, onConfirm = { onResolve(how, note) }) {
        TicketLines(k)
        if (missing > 0) {
            Text("Where are the $missing missing books?", color = Navy, fontWeight = FontWeight.SemiBold)
            RoyalToggle("In the godown (never packed)", how == "godown") { how = "godown" }
            RoyalToggle("At the stall (found there)", how == "stall") { how = "stall" }
            RoyalToggle("Lost (write off)", how == "lost") { how = "lost" }
        }
        if (damaged > 0) Muted("The $damaged damaged books are written off. To replace them, add them to the stall's next pack.")
        RoyalField(note, { note = it.take(500) }, "Note to the seller (optional)")
    }
}

private data class PackLine(val bookId: String, val title: String, val language: String, val sold: Int, val qty: Int)

/** Full screen: change quantities, remove or add books, then pack. Starts with exactly what the stall sold. */
@Composable
internal fun RestockEditor(
    session: LiveSession,
    restockId: String,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onClose: () -> Unit
) {
    val r = session.restockList("pending").firstOrNull { it.optString("id") == restockId }
    DisposableEffect(Unit) {
        session.adminFullScreen = true
        onDispose { session.adminFullScreen = false }
    }
    BackHandler(onBack = onClose)
    val godowns = (session.directory + session.locations).filter { it.optString("kind") == "godown" }.distinctBy { it.optString("id") }
    var godownId by remember { mutableStateOf(godowns.maxByOrNull { g -> session.stock.filter { it.optString("location_id") == g.optString("id") }.sumOf { it.optInt("quantity") } }?.optString("id").orEmpty()) }
    val revision = r?.optLong("revision") ?: 0L
    val lines = remember(restockId, revision) {
        mutableStateListOf<PackLine>().apply {
            r?.optJSONArray("lines").toObjectList().forEach { l ->
                val sold = l.optInt("sold")
                add(PackLine(l.optString("bookId"), l.optString("title"), l.optString("language"), sold, minOf(sold, session.stockAt(godownId, l.optString("bookId")))))
            }
        }
    }
    var search by remember { mutableStateOf("") }
    var skip by remember { mutableStateOf(false) }
    val stock = remember(session.stock, godownId) { session.stock.filter { it.optString("location_id") == godownId }.associate { it.optString("book_id") to it.optInt("quantity") } }
    val matches = if (search.isBlank()) emptyList() else bookOptionsFromStock(session, godownId)
        .filter { b -> lines.none { it.bookId == b.id } && listOf(b.title, b.language, b.sku).any { it.contains(search.trim(), true) } }.take(8)
    val units = lines.sumOf { it.qty }
    val tooMany = lines.any { it.qty > (stock[it.bookId] ?: 0) }

    Column(Modifier.fillMaxSize().background(RoyalNavy)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(r?.optString("locationName") ?: "Restock", color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, maxLines = 1)
                Text("Pack for the next day • sold ${r?.let { soldUnits(it) } ?: 0}", color = GoldSoft, style = MaterialTheme.typography.bodySmall)
            }
            if (r != null) TextButton(onClick = { skip = true }) { Text("Nothing to pack", color = GoldSoft) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(Ivory)) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (r == null) item(key = "gone") { RoyalEmpty(Icons.Filled.Inventory2, "This stall is already packed") }
                else {
                    if (godowns.size > 1) item(key = "godown") { LocationChips(godowns, godownId) { godownId = it } }
                    item(key = "add") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            RoyalSearchPill(search, "Add another book from the godown", { search = it })
                            if (search.isNotBlank() && matches.isEmpty()) Muted("No other book in this godown matches")
                        }
                    }
                    items(matches, key = { "m-" + it.id }) { b ->
                        Row(
                            Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(14.dp)).background(Color.White)
                                .bouncyClick { lines.add(0, PackLine(b.id, b.title, b.language, 0, 1)); search = "" }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(b.title, color = Navy, fontWeight = FontWeight.SemiBold)
                                Muted("${b.language} • ${b.available ?: 0} in godown")
                            }
                            Icon(Icons.Filled.Add, contentDescription = "Add ${b.title}", tint = Success)
                        }
                    }
                    if (lines.isEmpty()) item(key = "none") { RoyalEmpty(Icons.Filled.Inventory2, "No books in the pack. Add one above.") }
                    items(lines, key = { "l-" + it.bookId }) { l ->
                        PackRow(l, stock[l.bookId] ?: 0, Modifier.animateItem(), onQty = { q ->
                            val i = lines.indexOfFirst { it.bookId == l.bookId }
                            if (i >= 0) lines[i] = lines[i].copy(qty = q)
                        }) { lines.removeAll { it.bookId == l.bookId } }
                    }
                }
            }
            if (r != null) Surface(color = Color.White, shadowElevation = 12.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        AnimatedCount(units.toLong(), MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold), Navy, suffix = " books")
                        if (tooMany) Text("More than the godown has", color = Danger, style = MaterialTheme.typography.labelSmall)
                        else Muted("${lines.count { it.qty > 0 }} titles")
                    }
                    GoldPill("Pack and send", Icons.Filled.LocalShipping, enabled = units > 0 && !tooMany && godownId.isNotEmpty() && !session.busy && session.pending.isEmpty()) {
                        val arr = JSONArray()
                        lines.filter { it.qty > 0 }.forEach { arr.put(JSONObject().put("bookId", it.bookId).put("quantity", it.qty)) }
                        val body = JSONObject().put("requestId", newRequestId()).put("restockId", restockId).put("revision", revision).put("sourceId", godownId).put("lines", arr)
                        run {
                            try {
                                val p = submit("/restocks/pack", body)
                                session.message = "Pack #${p.optLong("challanNo")} sent to ${r.optString("locationName")}"
                                onClose()
                            } finally {
                                runCatching { refreshAll() }
                            }
                        }
                    }
                }
            }
        }
    }

    if (skip) RoyalDialog("Restock", "Nothing to pack?", { skip = false }, "Remove from list", onConfirm = {
        skip = false
        val body = JSONObject().put("requestId", newRequestId()).put("restockId", restockId).put("revision", revision)
        run { submit("/restocks/skip", body); session.message = "Removed from the restock list"; onClose(); refreshAll() }
    }) { Text("This list goes away and these books won't be suggested again.", color = Muted2) }
}

@Composable
private fun PackRow(l: PackLine, inGodown: Int, modifier: Modifier, onQty: (Int) -> Unit, onRemove: () -> Unit) {
    val over = l.qty > inGodown
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 2.dp, border = BorderStroke(if (over) 1.2.dp else 0.6.dp, if (over) Danger else GoldSoft)) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(l.title, color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f))
                IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, contentDescription = "Remove ${l.title}", tint = Muted2, modifier = Modifier.size(18.dp)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(end = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Muted(l.language + if (l.sold > 0) " • sold ${l.sold}" else " • added")
                    Text("$inGodown in godown", color = if (inGodown < l.sold || over) Danger else Success, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                }
                StepButton(Icons.Filled.Remove, "Less ${l.title}", filled = false, enabled = l.qty > 0) { onQty(l.qty - 1) }
                BasicTextField(
                    if (l.qty == 0) "" else "${l.qty}", { v -> onQty(v.filter(Char::isDigit).take(5).toIntOrNull() ?: 0) }, singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(color = if (over) Danger else Navy, textAlign = TextAlign.Center),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(56.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, Gold, RoundedCornerShape(10.dp)).padding(vertical = 8.dp)
                )
                StepButton(Icons.Filled.Add, "More ${l.title}", filled = true, enabled = l.qty < inGodown) { onQty(l.qty + 1) }
            }
        }
    }
}
