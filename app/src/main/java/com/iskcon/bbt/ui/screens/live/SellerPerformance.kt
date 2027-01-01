package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/*
 * The seller's Performance page: the month card, their sales as a table for each date, and for a month their attendance
 * and the incentive of each day, with how the stall's total is shared. All of it comes from /me/report.
 */

private suspend fun myReport(session: LiveSession, from: String, to: String) =
    JSONObject(request(queryPath("/me/report", mapOf("from" to from, "to" to to)), session.token))

/** [reload] changes when Refresh is pressed. [period] draws the choice of dates; [from]..[to] is what it chose. */
@Composable
internal fun SellerPerformance(session: LiveSession, from: String, to: String, reload: Int, period: @Composable () -> Unit) {
    val thisMonth = remember { thisMonthIst() }
    var month by remember { mutableStateOf(thisMonth) }
    var sales by remember { mutableStateOf<JSONObject?>(null) }
    var monthly by remember { mutableStateOf<JSONObject?>(null) }
    var salesError by remember { mutableStateOf("") }
    var monthError by remember { mutableStateOf("") }
    LaunchedEffect(from, to, reload) {
        sales = null; salesError = ""
        if (from.length != 10 || to.length != 10) return@LaunchedEffect
        try { sales = myReport(session, from, to) } catch (e: CancellationException) { throw e } catch (e: Exception) { salesError = e.message ?: "Could not load your sales" }
    }
    LaunchedEffect(month, reload) {
        monthly = null; monthError = ""
        try { monthly = myReport(session, "$month-01", YearMonth.parse(month).atEndOfMonth().toString()) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { monthError = e.message ?: "Could not load the month" }
    }
    LaunchedEffect(reload) { if (reload > 0 || session.payrollMe == null) try { refreshPayrollMe(session) } catch (e: CancellationException) { throw e } catch (_: Exception) { } }

    session.payrollMe?.let { MonthPayCard(it) }

    SectionTitle("My sales by date")
    period()
    if (salesError.isNotEmpty()) Text(salesError, color = Danger)
    else sales?.let { SalesTables(it) } ?: LoadingBlock(120)

    SectionTitle("My month")
    MonthSwitcher(month, thisMonth) { month = it }
    if (monthError.isNotEmpty()) Text(monthError, color = Danger)
    else monthly?.let { AttendanceMonth(it, month); IncentiveDays(it) } ?: LoadingBlock(220)
}

@Composable
private fun LoadingBlock(height: Int) = Box(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(20.dp)).shimmer())

// ------------------------------------------------------------------ sales, one table per date

@Composable
private fun SalesTables(r: JSONObject) {
    val days = r.optJSONArray("days").toObjectList().filter { it.optJSONArray("titles").toObjectList().isNotEmpty() }.sortedByDescending { it.optString("day") }
    if (days.isEmpty()) { RoyalEmpty(Icons.Filled.ReceiptLong, "No sales in this period"); return }
    val t = r.optJSONObject("totals") ?: JSONObject()
    if (days.size > 1) Surface(shape = RoundedCornerShape(16.dp), color = Navy, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Grand total", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text("${days.size} days • ${t.optInt("sales")} bills • ${t.optInt("books")} books", color = GoldSoft, style = MaterialTheme.typography.bodySmall)
            }
            Text(formatRupees(t.optLong("salesPaise")), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
        }
    }
    var shown by remember(r) { mutableStateOf(7) }
    days.take(shown).forEach { DayTable(it) }
    if (days.size > shown) TextButton(onClick = { shown += 14 }) { Text("Show more days (${days.size - shown} left)", color = Navy) }
    PaperButtons("My sales ${periodText(r.optString("from"), r.optString("to"))}") { ReportPdf.staff(it, r) }
}

@Composable
private fun DayTable(d: JSONObject) {
    val discount = d.optLong("discountPaise")
    Surface(shape = RoundedCornerShape(16.dp), color = Color.White, border = BorderStroke(1.dp, GoldSoft), modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().background(GoldSoft.copy(alpha = 0.35f)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(prettyDate(d.optString("day")), color = Navy, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("${d.optInt("sales")} ${if (d.optInt("sales") == 1) "bill" else "bills"}", color = Muted2, style = MaterialTheme.typography.bodySmall)
            }
            TableRow("Book", "Price", "Qty", "Amount", head = true)
            d.optJSONArray("titles").toObjectList().forEach { b ->
                HorizontalDivider(color = GoldSoft.copy(alpha = 0.6f))
                val free = b.optBoolean("free")
                TableRow(b.optString("title"), if (free) "Free" else formatRupees(b.optLong("pricePaise")), "${b.optInt("quantity")}", if (free) "–" else formatRupees(b.optLong("paise")), sub = b.optString("language"))
            }
            HorizontalDivider(color = Gold)
            if (discount > 0) {
                TableRow("Discount given", "", "", "−" + formatRupees(discount))
                HorizontalDivider(color = GoldSoft.copy(alpha = 0.6f))
            }
            TableRow("Total", "", "${d.optInt("books")}", formatRupees(d.optLong("salesPaise")), bold = true)
        }
    }
}

@Composable
private fun TableRow(a: String, price: String, qty: String, amount: String, sub: String = "", head: Boolean = false, bold: Boolean = false) {
    val color = if (head) Muted2 else Navy
    val style = if (head) MaterialTheme.typography.labelMedium else if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium
    val weight = if (bold) FontWeight.Bold else if (head) FontWeight.SemiBold else null
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (head) 6.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 6.dp)) {
            Text(a, color = color, style = style, fontWeight = weight)
            if (sub.isNotEmpty()) Text(sub, color = Muted2, style = MaterialTheme.typography.labelSmall)
        }
        if (price.isNotEmpty() || !bold) Text(price, color = color, style = style, fontWeight = weight, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(66.dp))
        Text(qty, color = color, style = style, fontWeight = weight, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(38.dp))
        Text(amount, color = color, style = style, fontWeight = weight, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(if (bold) 100.dp else 84.dp))
    }
}

// ------------------------------------------------------------------ attendance of the month

@Composable
private fun AttendanceMonth(r: JSONObject, month: String) {
    val t = r.optJSONObject("totals") ?: JSONObject()
    val byDay = remember(r) { r.optJSONArray("days").toObjectList().associateBy { it.optString("day") } }
    val today = LocalDate.now(ZoneId.of("Asia/Kolkata"))
    RoyalPanel("Attendance", icon = Icons.Filled.CalendarMonth) {
        Row(Modifier.fillMaxWidth()) {
            Count("${t.optInt("daysPresent")}", "Present", Success, Modifier.weight(1f))
            Count("${t.optInt("daysAbsent")}", "Absent", Danger, Modifier.weight(1f))
            Count(minutesText(t.optInt("workedMinutes")), "Time worked", Navy, Modifier.weight(1.4f))
        }
        val ym = YearMonth.parse(month)
        val cells = List<Int?>(ym.atDay(1).dayOfWeek.value - 1) { null } + (1..ym.lengthOfMonth())
        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row { listOf("M", "T", "W", "T", "F", "S", "S").forEach { Text(it, color = Muted2, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) } }
            cells.chunked(7).forEach { week ->
                Row {
                    week.forEach { n ->
                        val date = n?.let { ym.atDay(it) }
                        val d = date?.let { byDay[it.toString()] }
                        val fill = when { d?.optBoolean("present") == true -> Success; d?.optBoolean("absent") == true -> Danger; else -> Color.Transparent }
                        Box(Modifier.weight(1f).aspectRatio(1.15f), contentAlignment = Alignment.Center) {
                            if (n != null) Box(
                                Modifier.size(32.dp).clip(CircleShape).background(fill).then(if (date == today) Modifier.border(1.5.dp, Gold, CircleShape) else Modifier),
                                contentAlignment = Alignment.Center
                            ) { Text("$n", color = if (fill != Color.Transparent) Color.White else if (date!! > today) Muted2.copy(alpha = 0.5f) else Navy, style = MaterialTheme.typography.labelLarge) }
                        }
                    }
                    repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Text("Green: present • Red: absent • No colour: no shift", color = Muted2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Count(value: String, label: String, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = Muted2, style = MaterialTheme.typography.labelSmall)
    }
}

// ------------------------------------------------------------------ incentive of each day

@Composable
private fun IncentiveDays(r: JSONObject) {
    val t = r.optJSONObject("totals") ?: JSONObject()
    val target = r.optLong("thresholdPaise")
    val divisor = r.optInt("creditDivisor", 2)
    val rate = r.optInt("rateBps")
    val days = r.optJSONArray("days").toObjectList().filter { it.optLong("teamPaise") > 0 || it.optLong("creditPaise") > 0 }.sortedByDescending { it.optString("day") }
    var shown by remember(r) { mutableStateOf(5) }
    RoyalPanel("Incentive for each day", icon = Icons.Filled.CardGiftcard) {
        KeyValue("Stall sold in my shifts", formatRupees(t.optLong("teamPaise")))
        KeyValue("My share of it", formatRupees(t.optLong("creditPaise")))
        KeyValue("My incentive", formatRupees(t.optLong("incentivePaise")), Success, bold = true)
        Text(
            "How it is split: the stall's sales of your shift ÷ $divisor is your share, the same for everyone present. When your shares of the month pass ${shortRupees(target)}, " +
                "you earn ${pct(rate)} of everything above it.",
            color = Muted2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp)
        )
        if (days.isEmpty()) Text("No shift sales this month yet", color = Muted2)
        days.take(shown).forEach { d ->
            val credit = d.optLong("creditPaise")
            val month = d.optLong("monthCreditPaise")
            val above = maxOf(0, month - target) - maxOf(0, month - credit - target)
            HorizontalDivider(color = GoldSoft)
            Column(Modifier.padding(vertical = 8.dp)) {
                Row {
                    Text(prettyDate(d.optString("day")), color = Navy, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(if (d.optLong("incentivePaise") > 0) "+" + formatRupees(d.optLong("incentivePaise")) else formatRupees(0), color = if (d.optLong("incentivePaise") > 0) Success else Muted2, fontWeight = FontWeight.Bold)
                }
                Text(
                    "Stall sold ${formatRupees(d.optLong("teamPaise"))}" + if (credit > 0) " ÷ $divisor = ${formatRupees(credit)} my share" else " • no share, not marked present",
                    color = Navy, style = MaterialTheme.typography.bodySmall
                )
                if (credit > 0) Text(
                    if (above > 0) "${pct(rate)} of ${formatRupees(above)} above ${shortRupees(target)}" else "Month so far ${formatRupees(month)} of ${shortRupees(target)}",
                    color = Muted2, style = MaterialTheme.typography.bodySmall
                )
            }
        }
        if (days.size > shown) TextButton(onClick = { shown = days.size }) { Text("Show all ${days.size} days", color = Navy) }
    }
}
