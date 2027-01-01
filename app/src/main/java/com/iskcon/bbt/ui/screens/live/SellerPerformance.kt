package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.NavyMid
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * My Performance: the earnings card of the chosen months, what was sold, how the incentive grew, and last the attendance
 * calendar. A tap on a day opens that day's full record. Figures: /payroll/me (money) and /me/report (sales, shifts).
 */

private const val MAX_MONTHS = 12
private val dayTitle = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)
private val shortMonth = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

private enum class Span(val label: String) { This("This month"), Last("Last month"), Pick("Custom") }

private class Figures(val report: JSONObject, val pays: List<JSONObject>)

private suspend fun myReport(session: LiveSession, from: String, to: String) =
    JSONObject(request(queryPath("/me/report", mapOf("from" to from, "to" to to)), session.token))

private fun monthsOf(first: YearMonth, last: YearMonth): List<YearMonth> = generateSequence(first) { it.plusMonths(1) }.takeWhile { it <= last }.toList()
private fun rangeLabel(first: YearMonth, last: YearMonth) = when {
    first == last -> first.format(shortMonth)
    first.year == last.year -> "${first.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)} – ${last.format(shortMonth)}"
    else -> "${first.format(shortMonth)} – ${last.format(shortMonth)}"
}

@Composable
internal fun MyPerformance(session: LiveSession) {
    val today = todayIst()
    val thisMonth = YearMonth.from(today)
    var span by remember { mutableStateOf(Span.This) }
    var first by remember { mutableStateOf(thisMonth) }
    var last by remember { mutableStateOf(thisMonth) }
    var picking by remember { mutableStateOf(false) }
    var calendar by remember { mutableStateOf(thisMonth) }
    var day by remember { mutableStateOf<LocalDate?>(null) }
    val periods = remember { mutableStateMapOf<String, Figures>() }
    val months = remember { mutableStateMapOf<YearMonth, List<JSONObject>>() }
    var error by remember { mutableStateOf("") }
    var monthError by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    val key = "$first $last"

    // What was loaded before stays on the page while the new figures come.
    LaunchedEffect(first, last, ProfileTabs.reload, attempt) {
        error = ""
        try {
            periods["$first $last"] = coroutineScope {
                val report = async { myReport(session, first.atDay(1).toString(), last.atEndOfMonth().toString()) }
                val pays = monthsOf(first, last).map { m -> async { JSONObject(request(queryPath("/payroll/me", mapOf("month" to m.toString())), session.token)) } }
                Figures(report.await(), pays.map { it.await() })
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Could not load your figures" }
    }
    LaunchedEffect(calendar, ProfileTabs.reload, attempt) {
        monthError = ""
        try { months[calendar] = myReport(session, calendar.atDay(1).toString(), calendar.atEndOfMonth().toString()).optJSONArray("days").toObjectList() }
        catch (e: CancellationException) { throw e } catch (e: Exception) { monthError = e.message ?: "Could not load the month" }
    }
    fun choose(s: Span, a: YearMonth, b: YearMonth) { span = s; first = a; last = b; calendar = b }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val chips = rememberScrollState()
        LaunchedEffect(span, chips.maxValue) { chips.animateScrollTo(if (span == Span.Pick) chips.maxValue else 0) } // the chosen months in full sight
        Row(Modifier.fillMaxWidth().horizontalScroll(chips), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoyalToggle(Span.This.label, span == Span.This) { choose(Span.This, thisMonth, thisMonth) }
            RoyalToggle(Span.Last.label, span == Span.Last) { thisMonth.minusMonths(1).let { choose(Span.Last, it, it) } }
            RoyalToggle(if (span == Span.Pick) rangeLabel(first, last) else Span.Pick.label, span == Span.Pick) { picking = true }
        }
        if (error.isNotEmpty()) TryAgain(error) { attempt++ }
        AnimatedContent(key to (periods[key] != null), transitionSpec = { (fadeIn(tween(320)) + slideInHorizontally(tween(320)) { it / 12 }) togetherWith fadeOut(tween(140)) }, label = "period") { (k, _) ->
            val p = periods[k]
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (p == null) { if (error.isEmpty()) { LoadingBlock(290); LoadingBlock(150) } }
                else {
                    Box(Modifier.staggerIn(0)) { if (p.pays.size == 1) p.pays[0].let { MonthPayCard(it, title = "${YearMonth.parse(it.optString("month")).format(shortMonth)} earnings") } else MonthsCard(p) }
                    if (p.pays.size == 1) p.pays[0].optJSONObject("payslip")?.let { PayslipCard(it, Modifier.staggerIn(1)) }
                    SoldPanel(p.report, Modifier.staggerIn(1))
                    IncentiveDays(p.report, Modifier.staggerIn(2)) { day = LocalDate.parse(it) }
                }
            }
        }
        // Opening or closing a shift, and asking for more time, while there is one today.
        if (sellShift(session, serverNow(session))?.phase in setOf("before", "can_open", "on_duty", "can_close")) { SectionTitle("Today's shift"); ShiftAttendanceBanner(session) }
        AttendanceMonth(calendar, thisMonth, months[calendar], monthError, { calendar = it }, { attempt++ }) { day = it }
        Spacer(Modifier.height(8.dp))
    }
    if (picking) MonthRangeDialog(first, last, thisMonth, { picking = false }) { a, b -> picking = false; choose(Span.Pick, a, b) }
    day?.let { DaySheet(session, it, today, { d -> day = d; calendar = YearMonth.from(d) }) { day = null } }
}

@Composable
private fun TryAgain(text: String, onRetry: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(text, color = Danger, modifier = Modifier.weight(1f))
    TextButton(onClick = onRetry) { Text("Try again") }
}

@Composable
private fun LoadingBlock(height: Int) = Box(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(20.dp)).shimmer())

// ------------------------------------------------------------------ several months

/** A salary belongs to months that were worked or already have a payslip, and to the running month. */
private fun paid(p: JSONObject): Boolean = p.optJSONObject("payslip") != null || p.optInt("shiftsPresent") > 0 || p.optString("month") == thisMonthIst()
private fun salaryOf(p: JSONObject): Long = if (paid(p)) p.optLong("salaryPaise") else 0
private fun incentiveIn(p: JSONObject): Long = (p.optJSONObject("payslip") ?: p).optLong("incentivePaise")

/** The blue card for more than one month: the total, and each month below it. */
@Composable
private fun MonthsCard(p: Figures) {
    val salary = p.pays.sumOf { salaryOf(it) }
    val incentive = p.pays.sumOf { incentiveIn(it) }
    Box(
        Modifier.fillMaxWidth().shadow(10.dp, RoundedCornerShape(24.dp), ambientColor = NavyDeep, spotColor = NavyDeep).clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(NavyDeep, Navy, NavyMid)))
    ) {
        RotatingMandala(Modifier.size(180.dp).align(Alignment.TopEnd).offset(x = 60.dp, y = (-60).dp), alpha = 0.12f)
        Column(Modifier.padding(18.dp)) {
            Text("Earnings of ${p.pays.size} months", color = GoldSoft, style = MaterialTheme.typography.labelLarge)
            AnimatedRupees(salary + incentive, MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif, fontSize = 32.sp), Color.White, fontWeight = FontWeight.Bold)
            Text("Salary ${formatRupees(salary)} + incentive ${formatRupees(incentive)}", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))
            p.pays.asReversed().forEach { m ->
                HorizontalDivider(color = Color.White.copy(alpha = 0.16f))
                Row(Modifier.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(monthLabel(m.optString("month")), color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("My share of sales ${formatRupees(m.optLong("creditPaise"))}", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(formatRupees(salaryOf(m) + incentiveIn(m)), color = Color.White, fontWeight = FontWeight.Bold)
                        if (incentiveIn(m) > 0) Text("incentive ${formatRupees(incentiveIn(m))}", color = Color(0xFFFFE08A), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/** Tap the first month, then the last one. */
@Composable
private fun MonthRangeDialog(first: YearMonth, last: YearMonth, max: YearMonth, onClose: () -> Unit, onPick: (YearMonth, YearMonth) -> Unit) {
    var a by remember { mutableStateOf(first) }
    var b by remember { mutableStateOf<YearMonth?>(last) }
    var year by remember { mutableIntStateOf(last.year) }
    val end = b ?: a
    val count = monthsOf(a, end).size
    RoyalDialog("My Performance", if (b == null) "Now tap the last month" else rangeLabel(a, end), onClose, "Show", confirmEnabled = count <= MAX_MONTHS, onConfirm = { onPick(a, end) }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { year-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Year before", tint = Navy) }
            Text("$year", color = Navy, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            IconButton(enabled = year < max.year, onClick = { year++ }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Year after", tint = if (year < max.year) Navy else Muted2.copy(alpha = 0.4f)) }
        }
        (1..12).chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { n ->
                    val m = YearMonth.of(year, n)
                    val edge = m == a || m == end
                    val on = m <= max
                    Surface(
                        onClick = { if (b == null && m >= a) b = m else { a = m; b = null } }, enabled = on, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).height(46.dp),
                        color = if (edge) Navy else if (m > a && m < end) GoldSoft else Color.White, border = BorderStroke(1.dp, GoldSoft)
                    ) { Box(contentAlignment = Alignment.Center) { Text(m.format(DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)), color = if (edge) Color.White else if (on) Navy else Muted2.copy(alpha = 0.4f), fontWeight = FontWeight.Bold) } }
                }
            }
        }
        Text(if (count > MAX_MONTHS) "Choose up to $MAX_MONTHS months" else "Tap the first month, then the last one. For one month, tap it and press Show.", color = if (count > MAX_MONTHS) Danger else Muted2, style = MaterialTheme.typography.bodySmall)
    }
}

// ------------------------------------------------------------------ what I sold

@Composable
private fun Count(value: String, label: String, color: Color, modifier: Modifier) {
    FixedLetters {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = color, style = figureStyle(value), fontWeight = FontWeight.Bold, maxLines = 1)
            Text(label, color = Muted2, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** A long figure gets smaller letters, so that no digit is cut off on a narrow phone. */
@Composable
private fun figureStyle(value: String) = MaterialTheme.typography.titleLarge.let { if (value.length > 9) it.copy(fontSize = 17.sp) else it }

/** Figures side by side keep their size when the phone is set to large letters: a cut amount would be a wrong amount. */
@Composable
internal fun FixedLetters(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, minOf(d.fontScale, 1f)), content = content)
}

@Composable
private fun SoldPanel(r: JSONObject, modifier: Modifier) {
    val t = r.optJSONObject("totals") ?: JSONObject()
    val books = remember(r) { r.optJSONArray("books").toObjectList() }
    var all by remember(r) { mutableStateOf(false) }
    RoyalPanel("Books I sold", modifier, icon = Icons.Filled.ReceiptLong) {
        Column(Modifier.animateContentSize()) {
            Row(Modifier.fillMaxWidth()) {
                Count(formatRupees(t.optLong("salesPaise")), "Sales", Navy, Modifier.weight(1.5f))
                Count("${t.optInt("books")}", "Books", Navy, Modifier.weight(1f))
                Count("${t.optInt("sales")}", "Bills", Navy, Modifier.weight(1f))
            }
            if (books.isEmpty()) Text("No sales in this period yet", color = Muted2, modifier = Modifier.padding(top = 10.dp))
            else {
                Spacer(Modifier.height(12.dp))
                val most = books.maxOf { it.optInt("quantity") }.coerceAtLeast(1)
                books.take(if (all) books.size else 5).forEachIndexed { i, b -> BookBar(b, b.optInt("quantity") / most.toFloat(), i) }
                if (books.size > 5) TextButton(onClick = { all = !all }) { Text(if (all) "Show less" else "Show all ${books.size} titles", color = Navy, fontWeight = FontWeight.Bold) }
                PaperButtons("My sales ${periodText(r.optString("from"), r.optString("to"))}") { ReportPdf.staff(it, r) }
            }
        }
    }
}

@Composable
private fun BookBar(b: JSONObject, part: Float, i: Int) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(part) { grow.animateTo(part, tween(700, delayMillis = minOf(i, 6) * 70, easing = FastOutSlowInEasing)) }
    Column(Modifier.padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Row(Modifier.weight(1f).padding(end = 10.dp), verticalAlignment = Alignment.Bottom) {
                Text(b.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text("  ${b.optString("language")}", color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            Text("${b.optInt("quantity")}", color = Navy, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(GoldSoft.copy(alpha = 0.4f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(grow.value).clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Saffron, Gold))))
        }
    }
}

// ------------------------------------------------------------------ incentive of each day

/** "Stall sold ₹X ÷ 2 = ₹Y my share", and what it means for the month. */
@Composable
private fun IncentiveWords(d: JSONObject, r: JSONObject) {
    val target = r.optLong("thresholdPaise")
    val credit = d.optLong("creditPaise")
    val month = d.optLong("monthCreditPaise")
    val above = maxOf(0, month - target) - maxOf(0, month - credit - target)
    Text(
        "Stall sold ${formatRupees(d.optLong("teamPaise"))}" + if (credit > 0) " ÷ ${r.optInt("creditDivisor", 2)} = ${formatRupees(credit)} my share" else if (d.optBoolean("present")) ", no share yet" else ", no share: not marked present",
        color = Navy, style = MaterialTheme.typography.bodySmall
    )
    if (credit > 0) Text(
        if (above > 0) "${pct(r.optInt("rateBps"))} of ${formatRupees(above)} above ${shortRupees(target)}" else "My shares this month ${formatRupees(month)} of ${shortRupees(target)}. Incentive starts after that.",
        color = Muted2, style = MaterialTheme.typography.bodySmall
    )
}

@Composable
private fun IncentiveDays(r: JSONObject, modifier: Modifier, onDay: (String) -> Unit) {
    val t = r.optJSONObject("totals") ?: JSONObject()
    val target = r.optLong("thresholdPaise")
    val days = remember(r) { r.optJSONArray("days").toObjectList().filter { it.optLong("teamPaise") > 0 || it.optLong("creditPaise") > 0 }.sortedByDescending { it.optString("day") } }
    var shown by remember(r) { mutableIntStateOf(3) }
    RoyalPanel("How my incentive grew", modifier, icon = Icons.Filled.CardGiftcard) {
        Column(Modifier.animateContentSize()) {
            KeyValue("Stall sold in my shifts", formatRupees(t.optLong("teamPaise")))
            KeyValue("My share of it", formatRupees(t.optLong("creditPaise")))
            KeyValue("My incentive", formatRupees(t.optLong("incentivePaise")), Success, bold = true)
            Text(
                "The stall's sales of your shift ÷ ${r.optInt("creditDivisor", 2)} is your share. When your shares of a month pass ${shortRupees(target)}, you earn ${pct(r.optInt("rateBps"))} of everything above it.",
                color = Muted2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp)
            )
            if (days.isEmpty()) Text("No shift sales in this period yet", color = Muted2)
            days.take(shown).forEach { d ->
                val inc = d.optLong("incentivePaise")
                HorizontalDivider(color = GoldSoft)
                Row(Modifier.fillMaxWidth().clickable { onDay(d.optString("day")) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(prettyDate(d.optString("day")), color = Navy, fontWeight = FontWeight.Bold); IncentiveWords(d, r) }
                    Text(if (inc > 0) "+" + formatRupees(inc) else formatRupees(0), color = if (inc > 0) Success else Muted2, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Open the day", tint = Muted2, modifier = Modifier.size(20.dp))
                }
            }
            if (days.size > shown) TextButton(onClick = { shown += 10 }) { Text("Show more days", color = Navy, fontWeight = FontWeight.Bold) }
        }
    }
}

// ------------------------------------------------------------------ attendance of the month

@Composable
private fun AttendanceMonth(month: YearMonth, max: YearMonth, days: List<JSONObject>?, error: String, onMonth: (YearMonth) -> Unit, onRetry: () -> Unit, onDay: (LocalDate) -> Unit) {
    RoyalPanel("My attendance", icon = Icons.Filled.CalendarMonth) {
        MonthSwitcher(month.toString(), max.toString()) { onMonth(YearMonth.parse(it)) }
        if (error.isNotEmpty() && days == null) TryAgain(error, onRetry)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Count(days?.let { l -> "${l.count { it.optBoolean("present") }}" } ?: "–", "Present", Success, Modifier.weight(1f))
            Count(days?.let { l -> "${l.count { it.optBoolean("absent") }}" } ?: "–", "Absent", Danger, Modifier.weight(1f))
            Count(days?.let { l -> minutesText(l.sumOf { it.optInt("workedMinutes") }) } ?: "–", "Time worked", Navy, Modifier.weight(1.4f))
        }
        AnimatedContent(month, transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            (slideInHorizontally(tween(320)) { it * dir } + fadeIn(tween(320))) togetherWith (slideOutHorizontally(tween(320)) { -it * dir } + fadeOut(tween(200)))
        }, label = "calendar") { m -> MonthDays(m, if (m == month) days else null, onDay) }
        Text("Tap a day to see its books, stall and incentive.", color = Navy, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
        Text("Green: present. Red: absent. Dot: I sold books.", color = Muted2, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun MonthDays(month: YearMonth, days: List<JSONObject>?, onDay: (LocalDate) -> Unit) {
    val byDay = remember(days) { days.orEmpty().associateBy { it.optString("day") } }
    val today = todayIst()
    val cells = List<Int?>(month.atDay(1).dayOfWeek.value - 1) { null } + (1..month.lengthOfMonth())
    val pop = remember(days != null) { Animatable(0f) }
    LaunchedEffect(days != null) { if (days != null) pop.animateTo(1f, tween(700)) }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row { listOf("M", "T", "W", "T", "F", "S", "S").forEach { Text(it, color = Muted2, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) } }
        cells.chunked(7).forEach { week ->
            Row {
                week.forEach { n ->
                    val date = n?.let { month.atDay(it) }
                    val d = date?.let { byDay[it.toString()] }
                    val fill = when { d?.optBoolean("present") == true -> Success; d?.optBoolean("absent") == true -> Danger; else -> Color.Transparent }
                    val open = date != null && date <= today
                    Box(Modifier.weight(1f).aspectRatio(1.05f).then(if (open) Modifier.clip(CircleShape).clickable(onClickLabel = "Open this day") { onDay(date!!) } else Modifier), contentAlignment = Alignment.Center) {
                        if (n != null) {
                            Box(Modifier.size(34.dp).graphicsLayer { val s = (pop.value * 1.7f - n * 0.7f / 31f).coerceIn(0f, 1f); scaleX = s; scaleY = s }.clip(CircleShape).background(fill))
                            if (date == today) Box(Modifier.size(38.dp).border(1.8.dp, Gold, CircleShape))
                            Text("$n", color = if (fill != Color.Transparent && pop.value > 0.5f) Color.White else if (!open) Muted2.copy(alpha = 0.5f) else Navy, style = MaterialTheme.typography.labelLarge)
                            if ((d?.optInt("sales") ?: 0) > 0) Box(Modifier.align(Alignment.BottomCenter).size(5.dp).clip(CircleShape).background(Saffron))
                        }
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ------------------------------------------------------------------ one day's full record

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaySheet(session: LiveSession, day: LocalDate, today: LocalDate, onDay: (LocalDate) -> Unit, onClose: () -> Unit) {
    val loaded = remember { mutableStateMapOf<LocalDate, JSONObject>() }
    var error by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(day, attempt) {
        error = ""
        try { loaded[day] = myReport(session, day.toString(), day.toString()) } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Could not load this day" }
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ivory) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onDay(day.minusDays(1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Day before", tint = Navy) }
            AnimatedContent(day, modifier = Modifier.weight(1f), transitionSpec = { daySlide(targetState > initialState) }, label = "dayTitle") {
                Text(it.format(dayTitle), color = Navy, fontFamily = FontFamily.Serif, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            IconButton(enabled = day < today, onClick = { onDay(day.plusDays(1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Day after", tint = if (day < today) Navy else Muted2.copy(alpha = 0.3f)) }
        }
        AnimatedContent(day, transitionSpec = { daySlide(targetState > initialState) }, label = "dayRecord") { shown ->
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val r = loaded[shown]
                if (r != null) DayRecord(r) else if (error.isNotEmpty()) TryAgain(error) { attempt++ } else { LoadingBlock(90); LoadingBlock(220) }
            }
        }
    }
}

private fun daySlide(forward: Boolean) = (if (forward) 1 else -1).let { dir ->
    (slideInHorizontally(tween(280)) { it / 2 * dir } + fadeIn(tween(280))) togetherWith (slideOutHorizontally(tween(280)) { -it / 2 * dir } + fadeOut(tween(160)))
}

@Composable
private fun DayRecord(r: JSONObject) {
    val d = r.optJSONArray("days").toObjectList().firstOrNull() ?: JSONObject()
    val shifts = d.optJSONArray("shifts").toObjectList()
    val stalls = r.optJSONArray("stalls").toObjectList()
    val inc = d.optLong("incentivePaise")
    Surface(shape = RoundedCornerShape(20.dp), color = Navy, modifier = Modifier.fillMaxWidth().staggerIn(0)) {
        Row(Modifier.padding(vertical = 14.dp)) {
            listOf("Sales" to formatRupees(d.optLong("salesPaise")), "Books" to "${d.optInt("books")}", "Incentive" to formatRupees(inc)).forEachIndexed { i, (l, v) ->
                val m = Modifier.weight(if (i == 1) 0.8f else 1.2f)
                FixedLetters {
                    Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(v, color = if (i == 2 && inc > 0) Color(0xFFFFE08A) else Color.White, style = figureStyle(v), fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(l, color = GoldSoft, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
    if (shifts.isEmpty()) Text("No shift on this day", color = Muted2)
    shifts.forEach { s ->
        val status = s.optString("status")
        Surface(shape = RoundedCornerShape(16.dp), color = Color.White, border = BorderStroke(1.dp, GoldSoft), modifier = Modifier.fillMaxWidth().staggerIn(1)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Filled.Storefront, contentDescription = null, tint = Saffron)
                Column(Modifier.weight(1f)) {
                    Text(s.optString("locationName"), color = Navy, fontWeight = FontWeight.Bold)
                    Text("Shift ${clockText(s.optString("startsAt"))} – ${clockText(s.optString("endsAt"))}", color = Muted2, style = MaterialTheme.typography.bodySmall)
                    if (s.clean("checkinAt").isNotEmpty()) Text(
                        "Opened ${clockText(s.optString("checkinAt"))}" + (if (s.clean("checkoutAt").isNotEmpty()) ", closed ${clockText(s.optString("checkoutAt"))}, worked ${minutesText(s.optInt("workedMinutes"))}" else ""),
                        color = Navy, style = MaterialTheme.typography.bodySmall
                    )
                }
                RoyalTag(presence(status), if (status.startsWith("absent")) Danger else if (status == "not_yet") Muted2 else Success)
            }
        }
    }
    if (stalls.isEmpty()) Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = Muted2); Text("No books sold by me on this day", color = Muted2)
    }
    stalls.forEach { StallTable(it) }
    if (d.optLong("teamPaise") > 0 || d.optLong("creditPaise") > 0) RoyalPanel("Incentive of this day", Modifier.staggerIn(3), icon = Icons.Filled.CardGiftcard) {
        KeyValue("Earned", formatRupees(inc), if (inc > 0) Success else Navy, bold = true)
        IncentiveWords(d, r)
    }
}

/** Every book I sold at one stall on that day. */
@Composable
private fun StallTable(s: JSONObject) {
    val bills = s.optInt("sales")
    val discount = s.optLong("discountPaise")
    Surface(shape = RoundedCornerShape(16.dp), color = Color.White, border = BorderStroke(1.dp, GoldSoft), modifier = Modifier.fillMaxWidth().staggerIn(2)) {
        Column {
            Row(Modifier.fillMaxWidth().background(GoldSoft.copy(alpha = 0.35f)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text("Books sold at ${s.optString("locationName")}", color = Navy, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("$bills ${if (bills == 1) "bill" else "bills"}", color = Muted2, style = MaterialTheme.typography.bodySmall)
            }
            TableRow("Book", "Price", "Qty", "Amount", head = true)
            s.optJSONArray("titles").toObjectList().forEach { b ->
                HorizontalDivider(color = GoldSoft.copy(alpha = 0.6f))
                val free = b.optBoolean("free")
                TableRow(b.optString("title"), if (free) "Free" else formatRupees(b.optLong("pricePaise")), "${b.optInt("quantity")}", if (free) "–" else formatRupees(b.optLong("paise")), sub = b.optString("language"))
            }
            HorizontalDivider(color = Gold)
            if (discount > 0) { TableRow("Discount given", "", "", "−" + formatRupees(discount)); HorizontalDivider(color = GoldSoft.copy(alpha = 0.6f)) }
            TableRow("Total", "", "${s.optInt("books")}", formatRupees(s.optLong("salesPaise")), bold = true)
        }
    }
}

@Composable
private fun TableRow(a: String, price: String, qty: String, amount: String, sub: String = "", head: Boolean = false, bold: Boolean = false) {
    val color = if (head) Muted2 else Navy
    val style = if (head) MaterialTheme.typography.labelMedium else if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium
    val weight = if (bold) FontWeight.Bold else if (head) FontWeight.SemiBold else null
    FixedLetters { Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (head) 6.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 6.dp)) {
            Text(a, color = color, style = style, fontWeight = weight)
            if (sub.isNotEmpty()) Text(sub, color = Muted2, style = MaterialTheme.typography.labelSmall)
        }
        if (price.isNotEmpty() || !bold) Text(price, color = color, style = style, fontWeight = weight, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(62.dp))
        Text(qty, color = color, style = style, fontWeight = weight, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(38.dp))
        Text(amount, color = color, style = style, fontWeight = weight, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(92.dp))
    } }
}
