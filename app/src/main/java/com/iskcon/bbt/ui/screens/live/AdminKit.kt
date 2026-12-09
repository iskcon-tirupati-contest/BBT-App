package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.NavyMid
import com.iskcon.bbt.ui.theme.Saffron
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

// Shared royal building blocks for admin screens: date field + range, cards, fields, hero banner, empty state.

internal val IstZone: ZoneId = ZoneId.of("Asia/Kolkata")
internal fun todayIst(): LocalDate = LocalDate.now(IstZone)
private val prettyDay = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)
internal fun prettyDate(iso: String): String = runCatching { LocalDate.parse(iso.take(10)).format(prettyDay) }.getOrDefault(iso)

/**
 * Tap-to-pick date (no typing). value / onChange use YYYY-MM-DD; "" means no date.
 * minDate / maxDate limit what can be picked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RoyalDateField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    clearable: Boolean = false,
    minDate: LocalDate? = null,
    maxDate: LocalDate? = null
) {
    var open by remember { mutableStateOf(false) }
    val has = value.length >= 10
    Surface(
        modifier.bouncyClick { open = true },
        shape = RoundedCornerShape(14.dp), color = Color.White,
        border = BorderStroke(1.dp, if (has) Gold else GoldSoft), shadowElevation = 1.dp
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(Color(0xFFFFF1D2), Color(0xFFFFE0A3)))),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = Saffron, modifier = Modifier.size(18.dp)) }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(label, color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Text(
                    if (has) prettyDate(value) else "Tap to pick",
                    color = if (has) Navy else Muted2, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (has) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (clearable && has) IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Close, contentDescription = "Clear date", tint = Muted2, modifier = Modifier.size(18.dp)) }
            else Spacer(Modifier.width(8.dp))
        }
    }
    if (open) {
        val initial = (runCatching { LocalDate.parse(value.take(10)) }.getOrNull() ?: todayIst()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initial,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    val d = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()
                    return (minDate == null || !d.isBefore(minDate)) && (maxDate == null || !d.isAfter(maxDate))
                }
            }
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }
                    open = false
                }) { Text("OK", color = Navy, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel", color = Muted2) } },
            colors = DatePickerDefaults.colors(containerColor = Color.White)
        ) {
            DatePicker(
                state = state,
                title = { Text(label, color = Navy, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 24.dp, top = 16.dp)) },
                colors = DatePickerDefaults.colors(
                    containerColor = Color.White,
                    selectedDayContainerColor = Navy, selectedDayContentColor = GoldSoft,
                    todayDateBorderColor = Gold, todayContentColor = Navy,
                    selectedYearContainerColor = Navy, selectedYearContentColor = GoldSoft,
                    headlineContentColor = Navy, weekdayContentColor = Muted2
                )
            )
        }
    }
}

/** Preset chips (Today, Yesterday, 7 days, This month, Last month) plus From / To pickers. */
@Composable
internal fun RoyalDateRange(from: String, to: String, onChange: (String, String) -> Unit, maxDays: Long? = null) {
    val today = remember { todayIst() }
    val presets = listOf(
        "Today" to (today to today),
        "Yesterday" to (today.minusDays(1) to today.minusDays(1)),
        "7 days" to (today.minusDays(6) to today),
        "This month" to (today.withDayOfMonth(1) to today),
        "Last month" to (today.minusMonths(1).withDayOfMonth(1) to today.withDayOfMonth(1).minusDays(1))
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { (label, r) ->
                AdminChip(label, from == r.first.toString() && to == r.second.toString()) { onChange(r.first.toString(), r.second.toString()) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoyalDateField("From", from, { f -> onChange(f, if (to < f) f else to) }, Modifier.weight(1f), maxDate = today)
            RoyalDateField("To", to, { t -> onChange(if (from > t) t else from, t) }, Modifier.weight(1f),
                minDate = runCatching { LocalDate.parse(from) }.getOrNull(), maxDate = today)
        }
        if (maxDays != null) Text("Up to $maxDays days • dates are IST", color = Muted2, style = MaterialTheme.typography.labelSmall)
    }
}

/** White card with a soft gold edge. */
@Composable
internal fun RoyalCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, padding: Int = 14, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.bouncyClick(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 1.5.dp, border = BorderStroke(0.6.dp, GoldSoft)
    ) { Column(Modifier.padding(padding.dp), content = content) }
}

/** Navy hero banner with mandala: label, big value, optional line and a row of figures. */
@Composable
internal fun RoyalHero(label: String, value: String, modifier: Modifier = Modifier, sub: String? = null, figures: List<Pair<String, String>> = emptyList()) {
    Box(
        modifier.fillMaxWidth().shadow(10.dp, RoundedCornerShape(24.dp), ambientColor = NavyDeep, spotColor = NavyDeep)
            .clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(NavyDeep, Navy, NavyMid)))
    ) {
        RotatingMandala(Modifier.size(170.dp).align(Alignment.TopEnd).offset(x = 50.dp, y = (-50).dp), alpha = 0.12f)
        Column(Modifier.padding(18.dp)) {
            Text(label, color = GoldSoft, style = MaterialTheme.typography.labelLarge)
            Text(value, color = Color.White, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, maxLines = 1)
            if (sub != null) Text(sub, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
            if (figures.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Surface(color = Color.White.copy(alpha = 0.10f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(vertical = 10.dp)) {
                        figures.forEach { (k, v) ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(v, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text(k, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Text field in the royal palette. */
@Composable
internal fun RoyalField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true
) {
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = singleLine, modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Gold, unfocusedBorderColor = GoldSoft, focusedLabelColor = Navy, cursorColor = Navy,
            focusedContainerColor = Color.White, unfocusedContainerColor = Color.White
        )
    )
}

/** Icon in a soft circle with a line of text, for empty lists. */
@Composable
internal fun RoyalEmpty(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(50)).background(GoldSoft.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Saffron, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(text, color = Muted2, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

/** Small "label  value" line used in detail cards. */
@Composable
internal fun KeyValue(label: String, value: String, valueColor: Color = Navy, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Muted2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text(value, color = valueColor, style = MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold)
    }
}
