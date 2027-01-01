package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.border
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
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
import org.json.JSONArray
import org.json.JSONObject
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToLong

// Monthly salary + incentive (Phase 21). Rules live on the server (payroll.ts):
//   each present member is credited shift sales ÷ 2; credits add up over the month; incentive = rate% of the part
//   above the threshold (₹1,50,000); payslip = fixed salary + incentive, generated on the 1st for last month.

private fun JSONArray?.items(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

internal fun thisMonthIst(): String = YearMonth.now(ZoneId.of("Asia/Kolkata")).toString()
internal fun monthLabel(ym: String): String = runCatching {
    YearMonth.parse(ym).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
}.getOrDefault(ym)
private fun monthShort(ym: String): String = runCatching { YearMonth.parse(ym).format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)) }.getOrDefault(ym)
private fun nextMonth(ym: String, delta: Long): String = runCatching { YearMonth.parse(ym).plusMonths(delta).toString() }.getOrDefault(ym)

/** ₹1.5L / ₹15K style for thresholds and chips. */
internal fun shortRupees(paise: Long): String {
    val r = paise / 100.0
    fun t(v: Double) = if (v % 1.0 == 0.0) "%.0f".format(v) else "%.1f".format(v).removeSuffix(".0")
    return when {
        r >= 100_000 -> "₹" + t(r / 100_000) + "L"
        r >= 1_000 -> "₹" + t(r / 1_000) + "K"
        else -> formatRupees(paise)
    }
}
internal fun pct(bps: Int): String = (bps / 100.0).let { if (it % 1.0 == 0.0) "%.0f%%".format(it) else "%.2f%%".format(it) }
private fun rupeesFieldToPaise(s: String): Long? = s.replace(",", "").trim().toDoubleOrNull()?.takeIf { it >= 0 }?.let { (it * 100).roundToLong() }
private fun percentToBps(s: String): Int? = s.trim().toDoubleOrNull()?.takeIf { it in 0.0..100.0 }?.let { (it * 100).roundToLong().toInt() }
private fun paiseToField(p: Long): String = (p / 100.0).let { if (it % 1.0 == 0.0) "%.0f".format(it) else "%.2f".format(it) }

/** Seller home: refresh this month's earnings (called from refreshAll). */
suspend fun refreshPayrollMe(session: LiveSession) {
    session.payrollMe = JSONObject(request("/payroll/me", session.token))
}

// ------------------------------------------------------------------ month card (seller home, reports, staff profile)

/** Navy earnings card: credit this month, progress to the threshold, incentive unlocked, salary + incentive. */
@Composable
internal fun MonthPayCard(p: JSONObject, modifier: Modifier = Modifier, title: String? = null, onClick: (() -> Unit)? = null) {
    val credit = p.optLong("creditPaise")
    val threshold = p.optLong("thresholdPaise")
    val eligible = p.optBoolean("eligible")
    val rate = p.optInt("rateBps")
    val salary = p.optLong("salaryPaise")
    val incentive = p.optLong("incentivePaise")
    val target = if (threshold <= 0) 1f else (credit.toFloat() / threshold).coerceIn(0f, 1f)
    val grow = remember { Animatable(0f) }
    LaunchedEffect(target) { grow.animateTo(target, tween(900, easing = FastOutSlowInEasing)) }

    Box(
        modifier.fillMaxWidth()
            .shadow(10.dp, RoundedCornerShape(24.dp), ambientColor = NavyDeep, spotColor = NavyDeep)
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(NavyDeep, Navy, NavyMid)))
            .then(if (onClick != null) Modifier.bouncyClick(onClick = onClick) else Modifier)
    ) {
        RotatingMandala(Modifier.size(180.dp).align(Alignment.TopEnd).offset(x = 60.dp, y = (-60).dp), alpha = 0.12f)
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title ?: "${monthShort(p.optString("month"))} earnings", color = GoldSoft, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Surface(color = if (eligible) Gold else Color.White.copy(alpha = 0.12f), shape = RoundedCornerShape(50)) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (eligible) Icons.Filled.LockOpen else Icons.Filled.Lock, contentDescription = null, tint = if (eligible) NavyDeep else GoldSoft, modifier = Modifier.size(13.dp))
                        Text(
                            if (eligible) " Incentive unlocked" else " ${(target * 100).toInt()}% to ${shortRupees(threshold)}",
                            color = if (eligible) NavyDeep else GoldSoft, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Text("My sales credit", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
            AnimatedRupees(credit, MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif, fontSize = 32.sp), Color.White, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.14f))) {
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth(grow.value).clip(RoundedCornerShape(50))
                        .background(Brush.horizontalGradient(listOf(Saffron, Gold, Color(0xFFFFE08A))))
                )
            }
            Row {
                Text("₹0", color = Color.White.copy(alpha = 0.55f), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Text("Target ${shortRupees(threshold)}", color = Color.White.copy(alpha = 0.55f), style = MaterialTheme.typography.labelSmall)
            }
            Text(
                if (eligible) "${pct(rate)} of ${formatRupees(p.optLong("excessPaise"))} above ${shortRupees(threshold)}"
                else "${formatRupees(p.optLong("toThresholdPaise"))} more to unlock ${pct(rate)} incentive",
                color = if (eligible) Color(0xFFFFE08A) else Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            Surface(color = Color.White.copy(alpha = 0.10f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PayFigure("Salary", salary, Color.White, Modifier.weight(1f))
                    Box(Modifier.width(1.dp).height(28.dp).background(Color.White.copy(alpha = 0.25f)))
                    PayFigure("Incentive", incentive, Color(0xFFFFE08A), Modifier.weight(1f))
                    Box(Modifier.width(1.dp).height(28.dp).background(Color.White.copy(alpha = 0.25f)))
                    PayFigure(if (p.optJSONObject("payslip") != null) "Payslip" else "Total so far", salary + incentive, Color.White, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PayFigure(label: String, paise: Long, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedRupees(paise, MaterialTheme.typography.titleMedium, color, fontWeight = FontWeight.Bold)
        Text(label, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
    }
}

/** Royal month pill: gold arrow discs either side, the month in serif sliding left or right as it changes. */
@Composable
internal fun MonthSwitcher(month: String, max: String, onChange: (String) -> Unit) {
    Surface(shape = RoundedCornerShape(50), color = Color.White, border = BorderStroke(1.dp, GoldSoft), shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            MonthArrow(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month", true) { onChange(nextMonth(month, -1)) }
            AnimatedContent(
                targetState = month, modifier = Modifier.weight(1f),
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(300)) { it / 3 * dir } + fadeIn(tween(250))) togetherWith (slideOutHorizontally(tween(300)) { -it / 3 * dir } + fadeOut(tween(150)))
                },
                label = "month"
            ) { m ->
                Text(
                    monthLabel(m), color = Navy, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            MonthArrow(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month", month < max) { onChange(nextMonth(month, 1)) }
        }
    }
}

@Composable
private fun MonthArrow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (enabled) RoyalGold else Brush.linearGradient(listOf(GoldSoft.copy(alpha = 0.4f), GoldSoft.copy(alpha = 0.4f))))
            .bouncyClick(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = label, tint = if (enabled) NavyDeep else Muted2) }
}

/** Shift-by-shift credit lines. */
@Composable
private fun CreditLines(p: JSONObject) {
    val lines = p.optJSONArray("shifts").items()
    if (lines.isEmpty()) { Text("No shifts this month yet", color = Muted2); return }
    lines.asReversed().forEach { l ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Storefront, contentDescription = null, tint = if (l.optBoolean("present")) Saffron else Muted2, modifier = Modifier.size(18.dp))
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(l.optString("locationName"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(l.optString("day"), color = Muted2, style = MaterialTheme.typography.labelSmall)
            }
            when {
                l.optBoolean("live") -> RoyalTag("Live", Success)
                !l.optBoolean("present") -> RoyalTag("Absent", Danger)
                else -> Unit
            }
            Text("  " + formatRupees(l.optLong("creditPaise")), color = Navy, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PayslipCard(slip: JSONObject) {
    PayPanel("Payslip") {
        SlipLine("Fixed salary", formatRupees(slip.optLong("salaryPaise")))
        SlipLine("Sales credit", formatRupees(slip.optLong("creditPaise")))
        SlipLine("Above ${shortRupees(slip.optLong("thresholdPaise"))}", formatRupees(slip.optLong("excessPaise")))
        SlipLine("Incentive (${pct(slip.optInt("rateBps"))})", formatRupees(slip.optLong("incentivePaise")))
        Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(GoldSoft))
        SlipLine("Total pay", formatRupees(slip.optLong("totalPaise")), bold = true)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${slip.optInt("daysPresent")} days • ${slip.optInt("shiftsPresent")} shifts present", color = Muted2, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            if (!slip.isNull("paidAt")) RoyalTag("Paid", Success, solid = true) else RoyalTag("Not paid yet", Saffron)
        }
    }
}

@Composable
private fun SlipLine(label: String, value: String, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, color = if (bold) Navy else Muted2, modifier = Modifier.weight(1f), fontWeight = if (bold) FontWeight.Bold else null)
        Text(value, color = Navy, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
internal fun PayPanel(title: String, action: (@Composable () -> Unit)? = null, modifier: Modifier = Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, body: @Composable () -> Unit) {
    RoyalPanel(title, modifier, icon = icon, action = action) { body() }
}

/** Seller Reports → Incentives: any month's credit, incentive and payslip. */
@Composable
internal fun MyPayMonth(session: LiveSession) {
    val now = remember { thisMonthIst() }
    var month by remember { mutableStateOf(now) }
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(month, session.payrollMe) {
        error = ""
        val mine = session.payrollMe
        if (month == now && mine != null && mine.optString("month") == now) { data = mine; return@LaunchedEffect }
        runCatching { JSONObject(request(queryPath("/payroll/me", mapOf("month" to month)), session.token)) }
            .onSuccess { data = it }.onFailure { error = it.message ?: "Could not load"; data = null }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MonthSwitcher(month, now, { month = it })
        if (error.isNotEmpty()) Text(error, color = Danger)
        val p = data
        if (p == null && error.isEmpty()) Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(24.dp)).shimmer())
        if (p != null) {
            MonthPayCard(p, title = monthLabel(month))
            p.optJSONObject("payslip")?.let { PayslipCard(it) }
            PayPanel("How it works") {
                Text(
                    "Each shift's sales are divided by ${p.optInt("creditDivisor", 2)} and every present member gets that amount, " +
                        "however many people are on the shift. Once your month's credit crosses ${shortRupees(p.optLong("thresholdPaise"))}, " +
                        "you earn ${pct(p.optInt("rateBps"))} of everything above it, on top of your fixed salary.",
                    color = Muted2, style = MaterialTheme.typography.bodySmall
                )
            }
            PayPanel("Shifts this month") { CreditLines(p) }
        }
    }
}

// ------------------------------------------------------------------ admin

/** Admin → More → Payroll: everyone's month, rules, payslip generation and paid marks. */
@Composable
fun AdminPayrollTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject
) {
    val now = remember { thisMonthIst() }
    var month by remember { mutableStateOf(now) }
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var editRules by remember { mutableStateOf(false) }
    var editStaff by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(month, reload) {
        error = ""
        runCatching { JSONObject(request(queryPath("/payroll", mapOf("month" to month)), session.token)) }
            .onSuccess { data = it }.onFailure { error = it.message ?: "Could not load payroll" }
    }
    fun rid() = UUID.randomUUID().toString()
    val d = data
    val settings = d?.optJSONObject("settings")

    Column(Modifier.fillMaxSize().background(Ivory).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { MonthSwitcher(month, now, { data = null; month = it }) }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White)
                    .border(1.dp, GoldSoft, androidx.compose.foundation.shape.CircleShape).bouncyClick { reload++ },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = Navy) }
        }
        if (error.isNotEmpty()) Text(error, color = Danger)
        if (d == null && error.isEmpty()) repeat(3) { Box(Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(18.dp)).shimmer()) }
        if (d != null) {
            val totals = d.optJSONObject("totals") ?: JSONObject()
            val generated = d.optJSONObject("generated")
            val canGenerate = d.optBoolean("canGenerate")

            // Totals hero
            Box(
                Modifier.fillMaxWidth().staggerIn(0).shadow(10.dp, RoundedCornerShape(24.dp), ambientColor = NavyDeep, spotColor = NavyDeep)
                    .clip(RoundedCornerShape(24.dp)).background(RoyalNavy).shine(periodMs = 5200, alpha = 0.12f)
            ) {
                RotatingMandala(Modifier.size(170.dp).align(Alignment.TopEnd).offset(x = 50.dp, y = (-50).dp), alpha = 0.12f)
                Column(Modifier.padding(18.dp)) {
                    Text((if (generated != null) "Total payout" else "Payout so far").uppercase(), color = GoldSoft, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    AnimatedRupees(totals.optLong("totalPaise"), MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif), Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Row {
                        PayFigure("Salaries", totals.optLong("salaryPaise"), Color.White, Modifier.weight(1f))
                        PayFigure("Incentives", totals.optLong("incentivePaise"), Color(0xFFFFE08A), Modifier.weight(1f))
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${totals.optInt("eligible")}/${totals.optInt("staff")}", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("crossed ${shortRupees(settings?.optLong("thresholdPaise") ?: 0)}", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // Status + generate
            PayPanel(
                when {
                    generated != null -> "Payslips ready"
                    canGenerate -> "Payslips not generated"
                    else -> "Live month"
                },
                modifier = Modifier.staggerIn(1),
                icon = if (generated != null) Icons.Filled.CheckCircle else Icons.Filled.Storefront
            ) {
                Text(
                    when {
                        generated != null -> "Generated ${generated.optString("at").take(16).replace('T', ' ')} UTC" +
                            (if (generated.optBoolean("auto")) " automatically" else " by admin") +
                            " • ${totals.optInt("paid")} of ${totals.optInt("staff")} paid. Tap a person to mark paid."
                        canGenerate -> "This month is over. Generate payslips (they are also generated automatically once every shift is closed)."
                        else -> "Figures update as shifts close. Payslips are generated automatically on 1 ${monthShort(nextMonth(month, 1))}."
                    },
                    color = Muted2, style = MaterialTheme.typography.bodySmall
                )
                if (canGenerate) {
                    Spacer(Modifier.height(10.dp))
                    GoldPill(
                        if (generated != null) "Regenerate unpaid payslips" else "Generate payslips",
                        Icons.Filled.CheckCircle,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !session.busy && session.pending.isEmpty()
                    ) {
                        run {
                            val r = submit("/payroll/generate", JSONObject().put("requestId", rid()).put("month", month))
                            session.message = "Payslips generated: ${r.optInt("payslips")}"
                            reload++
                        }
                    }
                }
            }

            // Rules
            if (settings != null) PayPanel("Rules", action = {
                IconPill(Icons.Filled.Tune, "Edit", Saffron) { editRules = true }
            }, modifier = Modifier.staggerIn(2), icon = Icons.Filled.Tune) {
                RuleLine("Shift credit", "Sales ÷ ${settings.optInt("creditDivisor")} to every present member")
                RuleLine("Incentive unlocks at", formatRupees(settings.optLong("thresholdPaise")) + " a month")
                RuleLine("Default incentive", pct(settings.optInt("defaultIncentiveBps")) + " of the amount above")
                RuleLine("Default salary", formatRupees(settings.optLong("defaultSalaryPaise")) + " a month")
            }

            val rows = d.optJSONArray("rows").items()
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Staff", color = Navy, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                Text("  ${rows.size}", color = Gold, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                Box(Modifier.weight(1f).padding(start = 10.dp).height(1.dp).background(Brush.horizontalGradient(listOf(Gold, Color.Transparent))))
            }
            if (rows.isEmpty()) RoyalEmpty(Icons.Filled.Storefront, "No sellers yet")
            rows.forEachIndexed { i, r -> PayrollRow(r, generated != null, Modifier.staggerIn(i.coerceAtMost(10) + 3, 40)) { editStaff = r } }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (editRules && settings != null) RulesDialog(settings, onDismiss = { editRules = false }) { body ->
        run {
            submit("/payroll/settings", body.put("requestId", rid()))
            session.message = "Payroll rules saved"
            editRules = false
            reload++
        }
    }
    editStaff?.let { r ->
        StaffPayDialog(
            name = r.optString("name"), current = r, defaults = settings,
            paidToggle = if (d?.optJSONObject("generated") != null) !r.isNull("paidAt") else null,
            onDismiss = { editStaff = null },
            onSave = { salary, rate ->
                run {
                    submit("/staff/pay", JSONObject().put("requestId", rid()).put("staffId", r.optString("staffId"))
                        .put("monthlySalaryPaise", salary ?: JSONObject.NULL).put("incentiveRateBps", rate ?: JSONObject.NULL))
                    session.message = "Pay updated for ${r.optString("name")}" + if (d?.optJSONObject("generated") != null) ". Regenerate to apply to unpaid payslips." else ""
                    editStaff = null
                    reload++
                }
            },
            onTogglePaid = { paid ->
                run {
                    submit("/payroll/paid", JSONObject().put("requestId", rid()).put("month", month)
                        .put("staffIds", JSONArray().put(r.optString("staffId"))).put("paid", paid))
                    session.message = if (paid) "Marked paid: ${r.optString("name")}" else "Marked unpaid: ${r.optString("name")}"
                    editStaff = null
                    reload++
                }
            }
        )
    }
}

@Composable
private fun RuleLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, color = Muted2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text(value, color = Navy, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PayrollRow(r: JSONObject, generated: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val credit = r.optLong("creditPaise")
    val threshold = r.optLong("thresholdPaise").coerceAtLeast(1)
    val fraction = (credit.toFloat() / threshold).coerceIn(0f, 1f)
    val grow = remember { Animatable(0f) }
    LaunchedEffect(fraction) { grow.animateTo(fraction, tween(700, easing = FastOutSlowInEasing)) }
    val eligible = r.optBoolean("eligible")
    Surface(
        modifier.fillMaxWidth().bouncyClick(onClick = onClick), shape = RoundedCornerShape(20.dp), color = Color.White, shadowElevation = 2.dp,
        border = BorderStroke(if (eligible) 1.dp else 0.5.dp, if (eligible) Gold else GoldSoft)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RingAvatar(r.optString("name").ifBlank { "?" }, 44.dp)
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(r.optString("name"), color = Navy, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "Salary ${formatRupees(r.optLong("salaryPaise"))}${if (r.optBoolean("salaryCustom")) "*" else ""} • ${pct(r.optInt("rateBps"))}${if (r.optBoolean("rateCustom")) "*" else ""}",
                        color = Muted2, style = MaterialTheme.typography.labelSmall
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(formatRupees(r.optLong("totalPaise")), color = Navy, fontWeight = FontWeight.Bold)
                    when {
                        generated && !r.isNull("paidAt") -> RoyalTag("Paid", Success, solid = true)
                        generated -> RoyalTag("Unpaid", Saffron)
                        eligible -> Text("+ ${formatRupees(r.optLong("incentivePaise"))}", color = Success, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        else -> Unit
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(Color(0xFFEDE3CF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(grow.value).clip(RoundedCornerShape(50)).background(if (eligible) Brush.horizontalGradient(listOf(Gold, Success)) else Brush.horizontalGradient(listOf(Saffron, Gold))))
            }
            Row(Modifier.padding(top = 4.dp)) {
                Text("Credit ${formatRupees(credit)}", color = Muted2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Text(
                    if (eligible) "Incentive ${formatRupees(r.optLong("incentivePaise"))}" else "${(fraction * 100).toInt()}% of ${shortRupees(r.optLong("thresholdPaise"))}",
                    color = if (eligible) Success else Muted2, style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
private fun RulesDialog(s: JSONObject, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    var salary by remember { mutableStateOf(paiseToField(s.optLong("defaultSalaryPaise"))) }
    var rate by remember { mutableStateOf((s.optInt("defaultIncentiveBps") / 100.0).toString().removeSuffix(".0")) }
    var threshold by remember { mutableStateOf(paiseToField(s.optLong("thresholdPaise"))) }
    var divisor by remember { mutableStateOf(s.optInt("creditDivisor").toString()) }
    val sp = rupeesFieldToPaise(salary); val rb = percentToBps(rate); val tp = rupeesFieldToPaise(threshold); val dv = divisor.trim().toIntOrNull()?.takeIf { it in 1..20 }
    val valid = sp != null && rb != null && tp != null && dv != null
    RoyalDialog(
        kicker = "Payroll", title = "Rules", onDismiss = onDismiss,
        confirm = "Save rules", confirmEnabled = valid,
        onConfirm = {
            if (sp != null && rb != null && tp != null && dv != null) onSave(
                JSONObject()
                    .put("defaultSalaryPaise", sp)
                    .put("defaultIncentiveBps", rb)
                    .put("thresholdPaise", tp)
                    .put("creditDivisor", dv)
            )
        }
    ) {
        NumberField("Default monthly salary (₹)", salary) { salary = it }
        NumberField("Default incentive %", rate) { rate = it }
        NumberField("Incentive threshold per month (₹)", threshold) { threshold = it }
        NumberField("Divide each shift's sales by", divisor, decimal = false) { divisor = it }
        Text("Defaults apply to everyone without their own salary or %. Changes show at once in this month's figures.", color = Muted2, style = MaterialTheme.typography.labelSmall)
    }
}

/** Edit one person's salary and incentive % (unticked = use the default); optionally mark paid / unpaid. */
@Composable
internal fun StaffPayDialog(
    name: String,
    current: JSONObject,
    defaults: JSONObject?,
    paidToggle: Boolean?,
    onDismiss: () -> Unit,
    onSave: (Long?, Int?) -> Unit,
    onTogglePaid: (Boolean) -> Unit = {}
) {
    var ownSalary by remember { mutableStateOf(current.optBoolean("salaryCustom")) }
    var ownRate by remember { mutableStateOf(current.optBoolean("rateCustom")) }
    var salary by remember { mutableStateOf(paiseToField(current.optLong("salaryPaise"))) }
    var rate by remember { mutableStateOf((current.optInt("rateBps") / 100.0).toString().removeSuffix(".0")) }
    val sp = rupeesFieldToPaise(salary); val rb = percentToBps(rate)
    val valid = (!ownSalary || sp != null) && (!ownRate || rb != null)
    RoyalDialog(
        kicker = "Pay", title = name, onDismiss = onDismiss, dismiss = "Close",
        confirm = "Save pay", confirmEnabled = valid,
        onConfirm = { onSave(if (ownSalary) sp else null, if (ownRate) rb else null) },
        headerExtra = { RingAvatar(name.ifBlank { "?" }, 52.dp) }
    ) {
        Text("Salary", color = Muted2, style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoyalToggle("Default" + (defaults?.let { " ${shortRupees(it.optLong("defaultSalaryPaise"))}" } ?: ""), !ownSalary) { ownSalary = false }
            RoyalToggle("Own salary", ownSalary) { ownSalary = true }
        }
        AnimatedVisibility(ownSalary) { NumberField("Monthly salary (₹)", salary) { salary = it } }
        Text("Incentive", color = Muted2, style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoyalToggle("Default" + (defaults?.let { " ${pct(it.optInt("defaultIncentiveBps"))}" } ?: ""), !ownRate) { ownRate = false }
            RoyalToggle("Own %", ownRate) { ownRate = true }
        }
        AnimatedVisibility(ownRate) { NumberField("Incentive %", rate) { rate = it } }
        if (paidToggle != null) {
            Surface(
                shape = RoundedCornerShape(16.dp), color = if (paidToggle) Color(0xFFE6F6EC) else Color(0xFFFFF3DC),
                border = BorderStroke(1.dp, if (paidToggle) Success.copy(alpha = 0.5f) else Gold),
                modifier = Modifier.fillMaxWidth().bouncyClick { onTogglePaid(!paidToggle) }
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = if (paidToggle) Success else Saffron)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(if (paidToggle) "Paid" else "Not paid yet", color = Navy, fontWeight = FontWeight.Bold)
                        Text(
                            if (paidToggle) "Tap to mark unpaid" else "Tap to mark ${formatRupees(current.optLong("totalPaise"))} paid",
                            color = Muted2, style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, decimal: Boolean = true, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { v -> onChange(v.filter { it.isDigit() || (decimal && it == '.') }.take(12)) },
        label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Gold, unfocusedBorderColor = GoldSoft, focusedLabelColor = Navy, cursorColor = Navy,
            focusedContainerColor = Color.White, unfocusedContainerColor = Color.White
        ),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number)
    )
}

/** Staff profile: this month's earnings for one person, with an Edit pay button. */
@Composable
internal fun StaffPayCard(
    session: LiveSession,
    staffId: String,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject
) {
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var defaults by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(staffId, reload) {
        runCatching { JSONObject(request("/payroll/staff/$staffId", session.token)) }.onSuccess { data = it }
        if (defaults == null) runCatching { JSONObject(request("/payroll/settings", session.token)) }.onSuccess { defaults = it }
    }
    val p = data ?: return
    Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MonthPayCard(p, title = "${monthLabel(p.optString("month"))} pay")
        if (session.isSuperAdmin) TextButton(onClick = { editing = true }) {
            Icon(Icons.Filled.Edit, contentDescription = null, tint = Saffron, modifier = Modifier.size(16.dp))
            Text(" Edit salary & incentive %", color = Saffron)
        }
    }
    if (editing) StaffPayDialog(
        name = p.optString("name"), current = p, defaults = defaults, paidToggle = null,
        onDismiss = { editing = false },
        onSave = { salary, rate ->
            run {
                submit("/staff/pay", JSONObject().put("requestId", UUID.randomUUID().toString()).put("staffId", staffId)
                    .put("monthlySalaryPaise", salary ?: JSONObject.NULL).put("incentiveRateBps", rate ?: JSONObject.NULL))
                session.message = "Pay updated"
                editing = false
                reload++
            }
        }
    )
}
