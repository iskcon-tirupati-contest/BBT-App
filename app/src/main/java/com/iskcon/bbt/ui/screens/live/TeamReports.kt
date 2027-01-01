package com.iskcon.bbt.ui.screens.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/** "Share PDF" and "Print" for any report. [make] draws the file. */
@Composable
internal fun PaperButtons(subject: String, modifier: Modifier = Modifier, make: suspend (android.content.Context) -> File) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    fun go(use: (File) -> Unit) {
        if (busy) return
        busy = true; error = ""
        scope.launch {
            try { use(make(context)) } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Could not make the PDF" }
            busy = false
        }
    }
    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GoldPill(if (busy) "Making the PDF…" else "Share PDF", Icons.Filled.Share, enabled = !busy) { go { PurchasePdf.share(context, it, subject) } }
            IconPill(Icons.Filled.Print, "Print", enabled = !busy) { go { ReportPdf.print(context, it) } }
        }
        if (error.isNotEmpty()) Text(error, color = Danger, style = MaterialTheme.typography.bodySmall)
    }
}

private fun statusColor(s: String) = when (s) { "present", "on_duty" -> Success; "absent", "absent_not_closed" -> Danger; else -> Muted2 }

/** Every stall on every day: sales, books given, who was there with times and photos, and the cash count. */
@Composable
internal fun StallDaysReport(session: LiveSession, r: JSONObject) {
    val t = r.optJSONObject("totals") ?: JSONObject()
    val days = r.optJSONArray("days").toObjectList()
    val period = periodText(r.optString("from"), r.optString("to"))
    var viewing by remember { mutableStateOf<Pair<JSONObject, Boolean>?>(null) }
    RoyalHero("Sales at the stalls", formatRupees(t.optLong("netPaise")), sub = "${t.optInt("booksSold")} books sold • ${t.optInt("booksGiven")} books given to stalls",
        figures = listOf("Cash" to formatRupees(t.optLong("cashPaise")), "UPI" to formatRupees(t.optLong("upiPaise")), "Bills" to "${t.optInt("sales")}"))
    if (days.isEmpty()) { RoyalEmpty(Icons.Filled.Storefront, "Nothing happened at the stalls in this period"); return }
    PaperButtons("Stall report $period") { ReportPdf.stalls(it, r, session.token) }
    var shown by remember(r) { mutableIntStateOf(20) }
    days.take(shown).forEach { d ->
        RoyalCard(padding = 12) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.optString("locationName"), color = Navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Muted(prettyDate(d.optString("day")))
                }
                Text(formatRupees(d.optLong("netPaise")), color = Navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            }
            KeyValue("Cash / UPI", "${formatRupees(d.optLong("cashPaise"))} / ${formatRupees(d.optLong("upiPaise"))}")
            if (d.optLong("offlinePaise") > 0) KeyValue("UPI Online / Offline QR", "${formatRupees(d.optLong("upiPaise") - d.optLong("offlinePaise"))} / ${formatRupees(d.optLong("offlinePaise"))}")
            KeyValue("Books sold", "${d.optInt("booksSold")} in ${d.optInt("sales")} bills" + if (d.optInt("freeBooks") > 0) " + ${d.optInt("freeBooks")} free" else "")
            KeyValue("Books given to the stall", "${d.optInt("booksGiven")}" + if (d.optInt("booksTakenBack") > 0) " (${d.optInt("booksTakenBack")} taken back)" else "")
            KeyValue("Books left at the end", "${d.optInt("stockEnd")}")
            if (d.optLong("refundPaise") > 0) KeyValue("Returns (${d.optInt("booksReturned")} books)", "−" + formatRupees(d.optLong("refundPaise")), Danger)
            val people = d.optJSONArray("people").toObjectList()
            if (people.isEmpty()) Muted("Nobody was allocated")
            people.forEach { w ->
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(w.optString("name"), color = Navy, fontWeight = FontWeight.SemiBold)
                        Text(presence(w.optString("status")), color = statusColor(w.optString("status")), style = MaterialTheme.typography.labelMedium)
                        Muted("In ${clockText(w.clean("checkinAt"))} • Out ${clockText(w.clean("checkoutAt"))}" + (if (w.optInt("workedMinutes") > 0) " • ${minutesText(w.optInt("workedMinutes"))}" else "") +
                            if (w.optInt("extraMinutes") > 0) " (${minutesText(w.optInt("extraMinutes"))} extra)" else "")
                        Muted("${w.optInt("books")} books • ${formatRupees(w.optLong("salesPaise"))}")
                    }
                    // The same photo viewer as in Attendance; it reads checkin / checkout objects.
                    val row = JSONObject().put("staffName", w.optString("name")).put("locationName", d.optString("locationName"))
                    listOf(false, true).forEach { out ->
                        val id = w.clean(if (out) "checkoutPhotoId" else "checkinPhotoId").ifEmpty { null }
                        val at = w.clean(if (out) "checkoutAt" else "checkinAt")
                        if (id != null) row.put(if (out) "checkout" else "checkin", JSONObject().put("photoId", id).put("at", at))
                        Column(Modifier.padding(start = 6.dp)) { Thumb(session, id, if (out) "CLOSE" else "OPEN") { viewing = row to out } }
                    }
                }
            }
            d.optJSONArray("closings").toObjectList().filter { !it.isNull("countedCashPaise") }.forEach { x ->
                val diff = x.optLong("countedCashPaise") - x.optLong("expectedCashPaise")
                KeyValue("Cash counted by ${x.clean("closedBy").ifEmpty { "the system" }}", formatRupees(x.optLong("countedCashPaise")) + if (diff == 0L) "" else " (${if (diff > 0) "+" else "−"}${formatRupees(kotlin.math.abs(diff))})", if (diff == 0L) Success else Danger)
            }
        }
    }
    if (days.size > shown) TextButton(onClick = { shown += 20 }) { Text("Show more (${days.size - shown} left)", color = Navy) }
    val books = r.optJSONArray("books").toObjectList()
    if (books.isNotEmpty()) {
        SectionTitle("Books at this stall")
        RoyalCard(padding = 12) { books.forEach { KeyValue("${it.optString("title")} (${it.optString("language")})", "given ${it.optInt("given")} • sold ${it.optInt("sold")} • left ${it.optInt("left")}") } }
    } else if (days.isNotEmpty()) Muted("Choose one stall and one day to see each book: given, sold and left.")
    viewing?.let { (row, out) -> PhotoViewer(session, row, out) { viewing = null } }
}

/** All staff in the period; tap one for the full report. */
@Composable
internal fun StaffListReport(session: LiveSession, r: JSONObject, from: String, to: String) {
    var open by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf("") }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(open, from, to) {
        report = null; error = ""
        val id = open ?: return@LaunchedEffect
        try { report = JSONObject(request(queryPath("/reports/staff/$id", mapOf("from" to from, "to" to to)), session.token)) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Could not load the report" }
    }
    if (open != null) {
        BackHandler { open = null }
        MoreBackRow("Staff report", { open = null }) {
            IconPill(Icons.Filled.Person, "Profile") { session.openStaffId = open.orEmpty(); session.adminTab = AdminTab.Staff }
        }
        if (error.isNotEmpty()) Text(error, color = Danger)
        val rep = report
        if (rep == null) { if (error.isEmpty()) Muted("Loading…") } else StaffReport(rep)
        return
    }
    val rows = r.optJSONArray("rows").toObjectList().filter { q.isBlank() || it.optString("name").contains(q.trim(), true) || it.optString("username").contains(q.trim(), true) }.sortedByDescending { it.optLong("salesPaise") }
    CompactSearch(q) { q = it }
    if (rows.isEmpty()) RoyalEmpty(Icons.Filled.SearchOff, "Nobody found")
    val max = rows.maxOfOrNull { it.optLong("salesPaise") }?.coerceAtLeast(1) ?: 1
    rows.forEach { w ->
        BarRow(w.optString("name"), "${w.optInt("daysPresent")} days present, ${w.optInt("daysAbsent")} absent • ${w.optInt("books")} books • incentive ${formatRupees(w.optLong("incentivePaise"))}",
            formatRupees(w.optLong("salesPaise")), w.optLong("salesPaise").toFloat() / max) { open = w.optString("staffId") }
    }
}

/** One person's report: used by the admin, and by the staff for their own days. */
@Composable
internal fun StaffReport(r: JSONObject) {
    val s = r.optJSONObject("staff") ?: JSONObject()
    val t = r.optJSONObject("totals") ?: JSONObject()
    val days = r.optJSONArray("days").toObjectList().sortedBy { it.optString("day") }
    RoyalHero(s.optString("name"), formatRupees(t.optLong("salesPaise")), sub = "${t.optInt("books")} books • ${t.optInt("sales")} bills • ${periodText(r.optString("from"), r.optString("to"))}",
        figures = listOf("Present" to "${t.optInt("daysPresent")} days", "Absent" to "${t.optInt("daysAbsent")} days", "Incentive" to formatRupees(t.optLong("incentivePaise"))))
    PaperButtons("${s.optString("name")} report") { ReportPdf.staff(it, r) }
    RoyalCard(padding = 12) {
        KeyValue("Time worked", minutesText(t.optInt("workedMinutes")))
        if (t.optInt("extraMinutes") > 0) KeyValue("Extra time (approved)", minutesText(t.optInt("extraMinutes")), Success)
        KeyValue("Incentive till now", formatRupees(t.optLong("incentiveTillNowPaise")), Success)
    }
    if (days.size > 1) RoyalCard(padding = 12) {
        Text("Sales by day", color = Navy, fontWeight = FontWeight.Bold)
        SalesBars(remember(r) { days.map { JSONObject().put("salesPaise", it.optLong("salesPaise")).put("shifts", it.optJSONArray("shifts").toObjectList().size) } }, Modifier.fillMaxWidth().height(110.dp).padding(top = 8.dp))
        Row { Muted(prettyDate(days.first().optString("day"))); androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)); Muted(prettyDate(days.last().optString("day"))) }
    }
    val busy = days.reversed().filter { it.optJSONArray("shifts").toObjectList().isNotEmpty() || it.optInt("books") > 0 || it.optLong("salesPaise") > 0 }
    if (busy.isNotEmpty()) SectionTitle("Day by day")
    busy.forEach { d ->
        RoyalCard(padding = 12) {
            Row { Text(prettyDate(d.optString("day")), color = Navy, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); Text(formatRupees(d.optLong("salesPaise")), color = Navy, fontWeight = FontWeight.Bold) }
            d.optJSONArray("shifts").toObjectList().forEach { w ->
                Text("${w.optString("locationName")}: ${presence(w.optString("status"))}", color = statusColor(w.optString("status")), style = MaterialTheme.typography.bodySmall)
                Muted("In ${clockText(w.clean("checkinAt"))} • Out ${clockText(w.clean("checkoutAt"))}" + if (w.optInt("extraMinutes") > 0) " • ${minutesText(w.optInt("extraMinutes"))} extra" else "")
            }
            Muted("${d.optInt("books")} books • incentive ${formatRupees(d.optLong("incentivePaise"))}")
            if (d.optLong("teamPaise") > 0) Muted("Stall sold ${formatRupees(d.optLong("teamPaise"))} ÷ ${r.optInt("creditDivisor", 2)} = ${formatRupees(d.optLong("creditPaise"))} share")
        }
    }
    val books = r.optJSONArray("books").toObjectList()
    if (books.isNotEmpty()) {
        SectionTitle("Books sold")
        RoyalCard(padding = 12) { books.forEach { KeyValue("${it.optInt("quantity")} × ${it.optString("title")} (${it.optString("language")})", formatRupees(it.optLong("paise"))) } }
    }
}

private val BOOK_ORDERS = listOf("Most sold", "Least sold", "Most in godown", "Name")

/** Every title: sold in the period, and what is in the godown and at the stalls now. */
@Composable
internal fun BooksReport(r: JSONObject, place: String) {
    var order by remember { mutableIntStateOf(0) }
    var inGodown by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    var shown by remember(order, inGodown, q) { mutableIntStateOf(50) }
    val rows = remember(r, order, inGodown, q) {
        r.optJSONArray("rows").toObjectList()
            .filter { (!inGodown || it.optInt("godownQty") > 0) && (q.isBlank() || listOf("title", "sku", "language").any { k -> it.optString(k).contains(q.trim(), true) }) }
            .let { l ->
                when (order) {
                    0 -> l.sortedWith(compareByDescending<JSONObject> { it.optInt("sold") }.thenByDescending { it.optLong("salesPaise") })
                    1 -> l.sortedWith(compareBy<JSONObject> { it.optInt("sold") }.thenByDescending { it.optInt("godownQty") })
                    2 -> l.sortedByDescending { it.optInt("godownQty") }
                    else -> l.sortedBy { it.optString("title").lowercase() }
                }
            }
    }
    RoyalHero("Books sold", "${rows.sumOf { it.optInt("sold") }}", sub = "${rows.size} titles • ${place.ifBlank { "All stalls" }}",
        figures = listOf("Sales" to formatRupees(rows.sumOf { it.optLong("salesPaise") }), "In godown" to "${rows.sumOf { it.optInt("godownQty") }}", "At stalls" to "${rows.sumOf { it.optInt("stallQty") }}"))
    CompactSearch(q) { q = it }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BOOK_ORDERS.forEachIndexed { i, l -> AdminChip(l, order == i) { order = i } }
        AdminChip("Only books in godown", inGodown) { inGodown = !inGodown }
    }
    if (rows.isEmpty()) { RoyalEmpty(Icons.Filled.SearchOff, "No book found"); return }
    PaperButtons("Book report") { ReportPdf.books(it, r, rows, place.ifBlank { "All stalls" }, BOOK_ORDERS[order]) }
    val max = rows.maxOf { it.optInt("sold") }.coerceAtLeast(1)
    rows.take(shown).forEach { b ->
        BarRow(b.optString("title"), "${b.optString("language")} • ${formatRupees(b.optLong("salesPaise"))} • godown ${b.optInt("godownQty")} • stalls ${b.optInt("stallQty")}", "${b.optInt("sold")} sold", b.optInt("sold").toFloat() / max)
    }
    if (rows.size > shown) TextButton(onClick = { shown += 50 }) { Text("Show more (${rows.size - shown} left)", color = Navy) }
}

/** On the staff's own Sales page and home: their day as a paper to print or send. */
@Composable
internal fun MyReportButtons(session: LiveSession, from: String, to: String) {
    PaperButtons("My sales ${periodText(from, to)}") { ReportPdf.staff(it, JSONObject(request(queryPath("/me/report", mapOf("from" to from, "to" to to)), session.token))) }
}
