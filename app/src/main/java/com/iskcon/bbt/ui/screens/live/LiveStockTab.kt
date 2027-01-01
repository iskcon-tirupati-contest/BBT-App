package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AssignmentReturn
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime

private enum class StockView(val label: String) { Current("Current"), Received("Received"), Sent("Sent") }

internal val AmberInk = Color(0xFF9A6A00)

/** Languages get a steady colour of their own, so the spine on a card tells the language at a glance. */
private val spineColors = listOf(Color(0xFFE07B1F), Color(0xFF2F5BD3), Color(0xFF1F9D57), Color(0xFF6B5FD3), Color(0xFFC0392B), Color(0xFF128C8C), Color(0xFFB98222))
private fun spineColor(language: String) = spineColors[Math.floorMod(language.lowercase().hashCode(), spineColors.size)]

private fun JSONObject.text(key: String): String = optString(key).takeIf { it.isNotBlank() && it != "null" }.orEmpty()
internal fun istDate(iso: String): LocalDate? = runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(IstZone).toLocalDate() }.getOrNull()

/** Challans sent to this stall that nobody has checked yet. */
internal fun incomingChallans(session: LiveSession): Int =
    if (session.stallId.isEmpty()) 0
    else session.transfers.filter { it.optString("destination_id") == session.stallId && it.isNull("closed_at") }.distinctBy { it.optString("id") }.size

/** Seller's stall stock: what is here now, what came from the main BBT (check and approve), and what was sent back. */
@Composable
fun StockTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onSelectStall: (String) -> Unit
) {
    if (session.stallId.isEmpty()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RoyalEmpty(Icons.Filled.Inventory2, "Your stall shows here when you have a shift. To look at a stall now, tap it.")
            StallPicker(session, onSelectStall)
        }
        return
    }
    val challans = remember(session.transfers) { groupChallans(session.transfers) }
    val received = challans.filter { it.first.optString("destination_id") == session.stallId }
    val sent = challans.filter { it.first.optString("source_id") == session.stallId }
    val toCheck = received.filter { it.first.isNull("closed_at") }
    var view by remember(session.stallId) { mutableStateOf(if (toCheck.isNotEmpty()) StockView.Received else StockView.Current) }

    // Books may have been packed since the last refresh.
    LaunchedEffect(session.stallId) {
        runCatching { session.transfers = rows(request("/transfers", session.token)); session.stock = OfflineStore.lessUnsent(session, rows(request("/stock", session.token))) }
    }

    Column(Modifier.fillMaxSize()) {
        if (session.stallLocations.size > 1 && session.shiftUnavailableReason != null) Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) { StallPicker(session, onSelectStall) }
        Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
            RoyalSegmented(
                StockView.values().map { if (it == StockView.Received && toCheck.isNotEmpty()) "${it.label} (${toCheck.size})" else it.label },
                view.ordinal, { view = StockView.values()[it] }
            )
        }
        AnimatedContent(view, modifier = Modifier.weight(1f), transitionSpec = { slideByOrder() }, label = "stockView") { v ->
            when (v) {
                StockView.Current -> CurrentStock(session, toCheck.size, run, onRefresh = { run { refreshAll() } }) { view = StockView.Received }
                StockView.Received -> ChallanHistory(
                    received.filter { !it.first.isNull("closed_at") }, incoming = true,
                    empty = "No books received in these dates"
                ) {
                    if (toCheck.isNotEmpty()) {
                        item(key = "check-title") { SectionHeader("Check these books") }
                        itemsIndexed(toCheck, key = { _, c -> "check-" + c.first.optString("id") }) { i, (header, lines) ->
                            CheckChallanCard(session, header, lines, Modifier.staggerIn(i).animateItem(), run, submit, refreshAll)
                        }
                    }
                }
                StockView.Sent -> ChallanHistory(sent, incoming = false, empty = "Nothing sent back in these dates") {
                    item(key = "send-back") { SendBackCard(session, run, submit, refreshAll) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- current stock

@Composable
private fun CurrentStock(session: LiveSession, toCheck: Int, run: (suspend () -> Unit) -> Unit, onRefresh: () -> Unit, onCheck: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    var allFinishing by remember { mutableStateOf(false) }
    val finishing = remember(session.stock, session.stallId) { finishingFirst(session) }
    var search by remember { mutableStateOf("") }
    var language by remember { mutableStateOf("") } // "" = all books
    val inStock = session.stallStock.filter { it.optInt("quantity") > 0 }
    val languages = inStock.groupBy { it.optString("language") }.mapValues { (_, r) -> r.size }.toList().sortedByDescending { it.second }
    if (language.isNotEmpty() && languages.none { it.first == language }) language = ""
    val shown = inStock.filter { r ->
        (language.isEmpty() || r.optString("language") == language) &&
            (search.isBlank() || listOf("title", "language", "sku", "isbn").any { r.optString(it).contains(search.trim(), ignoreCase = true) })
    }.sortedBy { it.optString("title").lowercase() }

    if (asking) AskStockDialog(session, finishing, run) { asking = false }
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "hero") {
            MoreHero(
                kicker = if (session.openShift != null) "Shift open • " + session.locationName(session.stallId) else session.locationName(session.stallId),
                value = shown.sumOf { it.optLong("quantity") }, unit = "books here", modifier = Modifier.staggerIn(0),
                action = "Refresh", onAction = onRefresh,
                figures = listOf(
                    HeroFigure(shown.size.toLong(), "titles"),
                    HeroFigure(0, "value", formatRupees(shown.sumOf { it.optLong("quantity") * effectivePricePaise(it) }))
                ),
                note = if (session.openShift == null) "No shift is open at this stall now" else null
            )
        }
        if (toCheck > 0) item(key = "incoming") {
            NoticeCard(
                Icons.Filled.LocalShipping, "$toCheck ${if (toCheck == 1) "pack" else "packs"} from the main BBT to check",
                "Tap to check the books. They join your stock after that.", Modifier.staggerIn(1), onCheck
            )
        }
        if (session.canSellRole) item(key = "ask") { SaffronButton("Ask for stock", enabled = !session.busy, onClick = { asking = true }, icon = Icons.Filled.LocalShipping) }
        if (finishing.isNotEmpty() && search.isBlank() && language.isEmpty()) item(key = "finishing") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader("Finishing first", if (finishing.size > 5) (if (allFinishing) "Show less" else "Show all ${finishing.size}") else null) { allFinishing = !allFinishing }
                Surface(shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 2.dp, border = BorderStroke(0.6.dp, GoldSoft)) {
                    Column(Modifier.padding(horizontal = 14.dp)) {
                        finishing.take(if (allFinishing) finishing.size else 5).forEachIndexed { i, r ->
                            if (i > 0) androidx.compose.material3.HorizontalDivider(color = GoldSoft.copy(alpha = 0.6f))
                            FinishingRow(r)
                        }
                    }
                }
            }
        }
        item(key = "filters") {
            Column(Modifier.staggerIn(2), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RoyalSearchPill(search, "Search title or code", { search = it })
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoyalToggle("All books (${inStock.size})", language.isEmpty()) { language = "" }
                    languages.forEach { (l, n) -> RoyalToggle("$l ($n)", language == l) { language = l } }
                }
            }
        }
        if (shown.isEmpty()) item(key = "none") {
            RoyalEmpty(Icons.AutoMirrored.Filled.MenuBook, if (inStock.isEmpty()) "No books at this stall yet" else "No book matches")
        }
        items(shown, key = { "b-" + it.optString("book_id") }) { row -> StockBookCard(row, Modifier.animateItem()) }
    }
}

/** About how many days the copies here last at this stall's usual sales. */
private fun daysLeft(row: JSONObject): Double = row.optInt("quantity") / row.optDouble("per_day", 0.0)

/** Books that sell at this stall and last a week or less, the one that finishes first on top. */
private fun finishingFirst(session: LiveSession): List<JSONObject> =
    session.stallStock.filter { it.optDouble("per_day", 0.0) > 0.05 && daysLeft(it) <= 7 }.sortedWith(compareBy({ daysLeft(it) }, { -it.optDouble("per_day", 0.0) }))

private fun daysText(row: JSONObject): String = when {
    row.optInt("quantity") <= 0 -> "finished"
    daysLeft(row) < 1 -> "less than a day"
    else -> Math.round(daysLeft(row)).let { if (it == 1L) "about 1 day" else "about $it days" }
}

@Composable
private fun FinishingRow(row: JSONObject) {
    Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(row.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 2)
            Muted(tabName(row.optString("language")))
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("${row.optInt("quantity")} left", color = Navy, fontWeight = FontWeight.Bold)
            Text(daysText(row), color = if (daysLeft(row) < 5) Danger else Muted2, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** The seller picks what the stall needs; the admin and the godown get a message. */
@Composable
private fun AskStockDialog(session: LiveSession, finishing: List<JSONObject>, run: (suspend () -> Unit) -> Unit, onClose: () -> Unit) {
    val want = remember { mutableStateMapOf<String, Int>() }
    val requestId = remember { newRequestId() }
    var search by remember { mutableStateOf("") }
    val rows = session.stallStock
    val shown = if (search.isBlank()) (finishing.take(15) + rows.filter { (want[it.optString("book_id")] ?: 0) > 0 }).distinctBy { it.optString("book_id") }
    else sellRows(session).filter { r -> search.trim().split(' ').all { w -> "${r.optString("title")} ${r.optString("language")}".contains(w, ignoreCase = true) } }.take(20)
    val total = want.values.sum()
    RoyalDialog(
        session.locationName(session.stallId), "Ask for stock", onClose, if (total > 0) "Ask for $total" else "Ask", confirmEnabled = total > 0 && !session.busy,
        onConfirm = {
            val lines = JSONArray()
            want.filterValues { it > 0 }.forEach { (id, n) -> lines.put(JSONObject().put("bookId", id).put("quantity", n)) }
            run {
                request("/stalls/ask-stock", session.token, JSONObject().put("requestId", requestId).put("locationId", session.stallId).put("lines", lines))
                onClose()
                session.message = "Asked for $total books. The admin and the godown have the message."
            }
        }
    ) {
        RoyalSearchPill(search, "Find another book", { search = it })
        if (shown.isEmpty()) Muted(if (search.isBlank()) "Nothing is finishing soon. Search for the book you need." else "No book matches")
        shown.forEach { r ->
            val id = r.optString("book_id")
            val n = want[id] ?: 0
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 6.dp)) {
                    Text(r.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 2)
                    Muted("${tabName(r.optString("language"))}, ${r.optInt("quantity")} left")
                }
                StepButton(Icons.Filled.Remove, "5 less", filled = false, enabled = n > 0) { want[id] = maxOf(0, n - 5) }
                Text("$n", color = Navy, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.width(38.dp))
                StepButton(Icons.Filled.Add, "5 more", filled = true, enabled = n < 500 && (n > 0 || want.count { it.value > 0 } < 30)) { want[id] = n + 5 }
            }
        }
        if (session.message.isNotEmpty()) Text(session.message, color = Danger, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun StockBookCard(row: JSONObject, modifier: Modifier) {
    val qty = row.optInt("quantity")
    val price = effectivePricePaise(row)
    val max = maxPricePaise(row)
    val language = row.optString("language")
    val spine = spineColor(language)
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 2.dp, border = BorderStroke(0.6.dp, GoldSoft)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(5.dp).height(46.dp).clip(RoundedCornerShape(50)).background(Brush.verticalGradient(listOf(spine, spine.copy(alpha = 0.45f)))))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(row.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoyalTag(language, spine)
                    Text(
                        if (price <= 0) "Price not set" else formatRupees(price) + if (max > 0) " to ${formatRupees(max)}" else "",
                        color = if (price <= 0) Danger else Navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(52.dp)) {
                AnimatedCount(qty.toLong(), MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold), if (qty <= 3) Danger else Navy)
                Text(if (qty <= 3) "low" else "qty", color = if (qty <= 3) Danger else Muted2, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** Gold notice with an icon; the whole card is the button. */
@Composable
internal fun NoticeCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().bouncyClick(onClick = onClick).clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFFFFF4DE), Color(0xFFFDE2AE)))).shine(periodMs = 3600, alpha = 0.3f)
            .border(1.dp, Gold, RoundedCornerShape(18.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(RoyalGold), contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, tint = NavyDeep, modifier = Modifier.size(22.dp)) }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, color = Navy, fontWeight = FontWeight.Bold)
            Text(sub, color = Muted2, style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ---------------------------------------------------------------- check a pack

private data class Issue(val missing: Int = 0, val damaged: Int = 0)

/** Tick every book, or report missing / damaged copies. All fine = approve; otherwise a ticket goes to the admin. */
@Composable
internal fun CheckChallanCard(
    session: LiveSession,
    header: JSONObject,
    lines: List<JSONObject>,
    modifier: Modifier,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    val id = header.optString("id")
    val waiting = lines.filter { pendingQty(it) > 0 }
    val ticked = remember(id) { mutableStateMapOf<String, Boolean>() }
    val issues = remember(id) { mutableStateMapOf<String, Issue>() }
    var open by remember(id) { mutableStateOf(false) }
    var note by remember(id) { mutableStateOf("") }
    var confirm by remember(id) { mutableStateOf(false) }
    fun issue(l: JSONObject) = issues[l.optString("book_id")]
    val missing = waiting.sumOf { issue(it)?.missing ?: 0 }
    val damaged = waiting.sumOf { issue(it)?.damaged ?: 0 }
    val problems = missing + damaged
    val done = waiting.count { l -> ticked[l.optString("book_id")] == true || (issue(l)?.let { it.missing + it.damaged > 0 } == true) }
    val units = waiting.sumOf { pendingQty(it) }

    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = Color.White, shadowElevation = 5.dp, border = BorderStroke(1.dp, Gold)) {
        Column(Modifier.animateContentSize()) {
            Row(Modifier.fillMaxWidth().background(RoyalNavy).bouncyClick { open = !open }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(RoyalGold), contentAlignment = Alignment.Center) { Icon(Icons.Filled.LocalShipping, contentDescription = null, tint = NavyDeep) }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Pack #${header.optLong("challan_no")} from ${header.optString("source_name")}", color = Color.White, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    Text("${istTime(header.optString("created_at"))} • $units books, ${waiting.size} titles", color = GoldSoft, style = MaterialTheme.typography.bodySmall)
                }
                Text(if (open) "$done/${waiting.size}" else "Check", color = Gold, fontWeight = FontWeight.Bold)
            }
            if (open) Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Count each book and tick it.", color = Muted2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { waiting.forEach { l -> if (issue(l) == null) ticked[l.optString("book_id")] = true } }) { Text("Tick all") }
                }
                waiting.forEach { l ->
                    val book = l.optString("book_id")
                    CheckRow(
                        l, ticked[book] == true, issue(l),
                        onTick = { ticked[book] = ticked[book] != true; issues.remove(book) },
                        onIssue = { v -> ticked.remove(book); if (v == null) issues.remove(book) else issues[book] = v }
                    )
                }
                AnimatedVisibility(problems > 0, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    RoyalField(note, { note = it.take(500) }, "What is wrong? (optional)", singleLine = false)
                }
                GoldPill(
                    when {
                        done < waiting.size -> "Check ${waiting.size - done} more"
                        problems > 0 -> "Raise ticket ($problems books)"
                        else -> "Approve $units books"
                    },
                    if (problems > 0) Icons.Filled.Warning else Icons.Filled.Check, Modifier.fillMaxWidth(),
                    enabled = done == waiting.size && waiting.isNotEmpty() && !session.busy && session.pending.isEmpty()
                ) { confirm = true }
            }
        }
    }
    if (confirm) RoyalDialog(
        kicker = "Pack #${header.optLong("challan_no")}", title = if (problems > 0) "Raise a ticket?" else "Everything correct?",
        onDismiss = { confirm = false }, confirm = if (problems > 0) "Raise ticket" else "Approve", confirmEnabled = !session.busy,
        onConfirm = {
            confirm = false
            val arr = JSONArray()
            waiting.forEach { l -> arr.put(JSONObject().put("bookId", l.optString("book_id")).put("missing", issue(l)?.missing ?: 0).put("damaged", issue(l)?.damaged ?: 0)) }
            val body = JSONObject().put("requestId", newRequestId()).put("transferId", id).put("lines", arr)
            note.trim().takeIf { it.isNotEmpty() && problems > 0 }?.let { body.put("note", it) }
            run {
                val r = submit("/transfers/check", body)
                session.message = "${r.optInt("received")} books added to your stock" + if (problems > 0) ". Ticket sent to the admin" else ""
                refreshAll()
            }
        }
    ) {
        KeyValue("Added to your stock", "${units - problems} books")
        if (missing > 0) KeyValue("Missing", "$missing", Danger)
        if (damaged > 0) KeyValue("Damaged", "$damaged", Danger)
        Text(if (problems > 0) "The admin will see the ticket and decide." else "You can't change this after approving.", color = Muted2, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CheckRow(line: JSONObject, ticked: Boolean, issue: Issue?, onTick: () -> Unit, onIssue: (Issue?) -> Unit) {
    val qty = pendingQty(line)
    val bg by animateColorAsState(when { issue != null -> Color(0xFFFFF1F1); ticked -> Color(0xFFF0FAF3); else -> Color(0xFFFAF6EF) }, label = "checkBg")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(bg).animateContentSize().padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(if (ticked) Success else Color.White)
                    .border(1.5.dp, if (ticked) Success else Gold, CircleShape).bouncyClick(onClick = onTick),
                contentAlignment = Alignment.Center
            ) { if (ticked) Icon(Icons.Filled.Check, contentDescription = "Correct", tint = Color.White, modifier = Modifier.size(20.dp)) }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(line.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 2)
                Muted(line.optString("language"))
            }
            Text("$qty", color = Navy, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
            TextButton(onClick = { onIssue(if (issue == null) Issue() else null) }) { Text(if (issue == null) "Issue" else "Clear", color = Danger) }
        }
        if (issue != null) {
            IssueStepper("Missing", issue.missing, issue.missing + issue.damaged < qty) { onIssue(issue.copy(missing = it)) }
            IssueStepper("Damaged", issue.damaged, issue.missing + issue.damaged < qty) { onIssue(issue.copy(damaged = it)) }
        }
    }
}

@Composable
private fun IssueStepper(label: String, value: Int, canAdd: Boolean, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = 42.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Danger, modifier = Modifier.weight(1f))
        StepButton(Icons.Filled.Remove, "Less $label", filled = false, enabled = value > 0) { onChange(value - 1) }
        Text("$value", color = Navy, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.width(40.dp))
        StepButton(Icons.Filled.Add, "More $label", filled = true, enabled = canAdd) { onChange(value + 1) }
    }
}

// ---------------------------------------------------------------- history by date

/** Challans grouped by date, with date, status and book filters. [top] goes above the filters. */
@Composable
private fun ChallanHistory(
    challans: List<Pair<JSONObject, List<JSONObject>>>,
    incoming: Boolean,
    empty: String,
    top: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    val today = remember { todayIst() }
    var from by remember { mutableStateOf(today.minusDays(6).toString()) }
    var to by remember { mutableStateOf(today.toString()) }
    var search by remember { mutableStateOf("") }
    var only by remember { mutableStateOf(0) } // 0 all, 1 no issues / reached BBT, 2 tickets / on the way
    fun flagged(c: Pair<JSONObject, List<JSONObject>>) = if (incoming) c.first.text("ticket_status").isNotEmpty() else c.first.isNull("closed_at")
    val days = challans.filter { c ->
        val day = istDate(c.first.optString("created_at"))?.toString().orEmpty()
        day in from..to && (only == 0 || flagged(c) == (only == 2)) &&
            (search.isBlank() || c.second.any { l -> l.optString("title").contains(search.trim(), true) || l.optString("language").contains(search.trim(), true) })
    }.groupBy { istDate(it.first.optString("created_at")) }.toList()

    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        top()
        item(key = "filters") {
            Column(Modifier.staggerIn(1), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader("History")
                RoyalDateRange(from, to, { f, t -> from = f; to = t })
                RoyalSearchPill(search, "Search a book or language", { search = it })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("All", if (incoming) "Correct" else "Reached BBT", if (incoming) "Tickets" else "On the way").forEachIndexed { i, t -> RoyalToggle(t, only == i) { only = i } }
                }
            }
        }
        if (days.isEmpty()) item(key = "empty") { RoyalEmpty(Icons.Filled.Inventory2, empty) }
        days.forEach { (day, list) ->
            item(key = "d-$day") {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp).animateItem(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (day) { today -> "Today"; today.minusDays(1) -> "Yesterday"; else -> day?.let { prettyDate(it.toString()) }.orEmpty() },
                        color = Navy, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
                    )
                    Muted("${list.sumOf { c -> c.second.sumOf { it.optInt("dispatched") } }} books")
                }
            }
            items(list, key = { "h-" + it.first.optString("id") }) { (header, lines) -> HistoryCard(header, lines, incoming, Modifier.animateItem()) }
        }
    }
}

@Composable
private fun HistoryCard(header: JSONObject, lines: List<JSONObject>, incoming: Boolean, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    val ticket = header.text("ticket_status")
    val short = lines.sumOf { pendingQty(it) }
    val closed = !header.isNull("closed_at")
    RoyalCard(modifier, onClick = { open = !open }) {
        Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("#${header.optLong("challan_no")} • ${lines.sumOf { it.optInt("dispatched") }} books", color = Navy, fontWeight = FontWeight.Bold)
                    Muted((if (incoming) "From ${header.optString("source_name")}" else "To ${header.optString("destination_name")}") + " • ${istTime(header.optString("created_at"))}")
                }
                when {
                    ticket == "open" -> RoyalTag("Ticket open", Danger)
                    ticket == "resolved" -> RoyalTag("Ticket solved", AmberInk)
                    !closed -> RoyalTag("On the way", AmberInk)
                    short > 0 -> RoyalTag("$short short", Danger)
                    else -> RoyalTag(if (incoming) "Correct" else "Reached", Success)
                }
            }
            if (open) {
                lines.sortedBy { it.optString("title") }.forEach { l ->
                    val issue = listOfNotNull(
                        l.optInt("missing").takeIf { it > 0 }?.let { "$it missing" }, l.optInt("damaged").takeIf { it > 0 }?.let { "$it damaged" }
                    ).joinToString(", ")
                    KeyValue("${l.optString("title")} (${l.optString("language")})", "${l.optInt("dispatched")}" + if (issue.isEmpty()) "" else " • $issue", if (issue.isEmpty()) Navy else Danger)
                }
                header.text("notes").takeIf { it.isNotEmpty() && it != "Restock" }?.let { Muted("Note: $it") }
                header.text("ticket_note").takeIf { it.isNotEmpty() }?.let { Muted("Your ticket: $it") }
                if (ticket == "resolved") Muted(
                    "Admin: " + when (header.text("ticket_resolution")) {
                        "godown" -> "missing books were found in the godown"
                        "stall" -> "missing books were added to your stock"
                        else -> "books written off"
                    } + header.text("ticket_resolve_note").let { if (it.isEmpty()) "" else ". $it" }
                )
            }
        }
    }
}

// ---------------------------------------------------------------- send back to the main BBT

@Composable
private fun SendBackCard(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var open by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf("") }
    val lines = remember(session.stallId) { mutableStateListOf<LineDraft>() }
    val godowns = session.directory.filter { it.optString("kind") == "godown" }
    var godownId by remember(godowns.size) { mutableStateOf(godowns.firstOrNull()?.optString("id").orEmpty()) }
    if (!open) {
        NoticeCard(Icons.AutoMirrored.Filled.AssignmentReturn, "Send books back to the main BBT", "Damaged or slow-moving books", Modifier.staggerIn(0)) { open = true }
        return
    }
    RoyalPanel("Send back to the main BBT", icon = Icons.AutoMirrored.Filled.AssignmentReturn) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (godownId.isEmpty()) Text("Godown not found. Refresh and try again.", color = Danger)
            if (godowns.size > 1) LocationChips(godowns, godownId) { godownId = it }
            BookLinePicker(bookOptionsFromStock(session, session.stallId), lines)
            RoyalField(notes, { notes = it.take(500) }, "Reason (optional)")
            Text("The books leave your stock now. The godown confirms when they arrive.", color = Muted2, style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { open = false; lines.clear() }) { Text("Cancel", color = Muted2) }
                Box(Modifier.weight(1f))
                GoldPill("Send", Icons.Filled.LocalShipping, enabled = !session.busy && session.pending.isEmpty() && lines.isNotEmpty() && godownId.isNotEmpty()) {
                    val arr = linesToJson(session, lines) ?: return@GoldPill
                    val body = JSONObject().put("requestId", newRequestId()).put("sourceId", session.stallId)
                        .put("destinationId", godownId).put("notes", notes.trim()).put("lines", arr)
                    run {
                        val r = submit("/transfers/batch", body)
                        session.message = "Pack #${r.optLong("challanNo")} is on the way to the main BBT"
                        lines.clear(); notes = ""; open = false
                        refreshAll()
                    }
                }
            }
        }
    }
}
