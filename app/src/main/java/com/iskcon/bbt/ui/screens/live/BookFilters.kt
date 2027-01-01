package com.iskcon.bbt.ui.screens.live

import com.iskcon.bbt.ui.theme.NavyDeep
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import org.json.JSONObject

/*
 * Shop-style filters for a list of books, the same as the web admin (facets in team.js): a Filters button with counts,
 * and what is chosen as pills with an x. Ticks narrow the list together. The language has its own button inside the search box.
 */

internal enum class BookFlag(val label: String, val group: String) {
    NoMinimum("No minimum price", "Price"), NoMaximum("No maximum price", "Price"), NoBarcode("No barcode", "Barcode"), NoQuantity("No quantity", "Quantity"),
    NoCover("No cover photo", "Sell screen"), OnTop("Kept on top", "Sell screen");

    fun matches(row: JSONObject, quantity: (JSONObject) -> Int): Boolean = when (this) {
        NoMinimum -> effectivePricePaise(row) <= 0
        NoMaximum -> maxPricePaise(row) <= 0
        NoBarcode -> (row.optJSONArray("barcodes")?.length() ?: 0) == 0 && row.optString("isbn").let { it.isBlank() || it == "null" }
        NoQuantity -> quantity(row) <= 0
        NoCover -> row.optString("cover_id").let { it.isBlank() || it == "null" }
        OnTop -> row.optBoolean("pinned")
    }
}

/** What is chosen; [save] gives it as one string, so it survives turning the phone or opening a book. */
internal data class BookFilter(val flags: Set<BookFlag> = emptySet()) {
    val count get() = flags.size
    fun save() = flags.joinToString(",") { it.name }
    fun flip(f: BookFlag) = copy(flags = if (f in flags) flags - f else flags + f)

    /** [hideEmpty]: books with no copies are shown only when "No quantity" is chosen. */
    fun matches(row: JSONObject, hideEmpty: Boolean, quantity: (JSONObject) -> Int): Boolean =
        flags.all { it.matches(row, quantity) } && (!hideEmpty || BookFlag.NoQuantity in flags || quantity(row) > 0)

    companion object {
        fun read(s: String) = BookFilter(s.split(",").mapNotNull { n -> BookFlag.values().find { it.name == n } }.toSet())
    }
}

/** The Filters button and the chosen filters as pills with an x. [rows] is the list before these filters. */
@Composable
internal fun BookFilterBar(rows: List<JSONObject>, filter: BookFilter, hideEmpty: Boolean, quantity: (JSONObject) -> Int, onChange: (BookFilter) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(Modifier.bouncyClick { open = true }, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, Gold)) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.FilterList, contentDescription = null, tint = Navy, modifier = Modifier.size(18.dp))
                Text(if (filter.count > 0) "Filters (${filter.count})" else "Filters", color = Navy, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
            }
        }
        FilterPills(filter, onChange)
    }
    if (open) BookFilterDialog(rows, filter, hideEmpty, quantity, onChange) { open = false }
}

/** The same filters where space is short: a symbol button beside the search box. The pills go in a row of their own. */
@Composable
internal fun BookFilterButton(rows: List<JSONObject>, filter: BookFilter, hideEmpty: Boolean, quantity: (JSONObject) -> Int, onChange: (BookFilter) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Surface(Modifier.size(46.dp).bouncyClick { open = true }, shape = RoundedCornerShape(50), color = if (filter.count > 0) Navy else MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, Gold)) {
        Icon(Icons.Filled.FilterList, contentDescription = if (filter.count > 0) "Filters, ${filter.count} chosen" else "Filters", tint = if (filter.count > 0) GoldSoft else Navy, modifier = Modifier.padding(11.dp))
    }
    if (open) BookFilterDialog(rows, filter, hideEmpty, quantity, onChange) { open = false }
}

@Composable
internal fun BookFilterPills(filter: BookFilter, onChange: (BookFilter) -> Unit) {
    if (filter.count > 0) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { FilterPills(filter, onChange) }
}

@Composable
private fun FilterPills(filter: BookFilter, onChange: (BookFilter) -> Unit) {
    filter.flags.sortedBy { it.ordinal }.forEach { f -> ClosablePill(f.label) { onChange(filter.flip(f)) } }
    if (filter.count > 0) TextButton(onClick = { onChange(BookFilter()) }) { Text("Clear filters", color = Navy) }
}

@Composable
private fun BookFilterDialog(rows: List<JSONObject>, filter: BookFilter, hideEmpty: Boolean, quantity: (JSONObject) -> Int, onChange: (BookFilter) -> Unit, onClose: () -> Unit) {
    fun count(f: BookFilter) = rows.count { f.matches(it, hideEmpty, quantity) }
    val shown = count(filter)
    RoyalDialog("Filters", if (shown == 1) "1 book" else "%,d books".format(shown), onClose, "Show books", onConfirm = onClose, dismiss = "Close") {
        // Only a stall's list knows what is kept on top there.
        BookFlag.values().filter { f -> f != BookFlag.OnTop || rows.any { it.has("pinned") } }.groupBy { it.group }.forEach { (group, flags) ->
            Column {
                Text(group, color = Navy, fontWeight = FontWeight.Bold)
                flags.forEach { f -> FilterTick(f.label, count(filter.copy(flags = filter.flags + f)), f in filter.flags) { onChange(filter.flip(f)) } }
            }
        }
        if (filter.count > 0) TextButton(onClick = { onChange(BookFilter()) }) { Text("Clear filters", color = Navy) }
    }
}

@Composable
private fun FilterTick(label: String, count: Int, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp).alpha(if (count == 0 && !on) 0.45f else 1f), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = on, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = Navy, uncheckedColor = Gold))
        Text(label, color = Navy, modifier = Modifier.weight(1f).padding(start = 10.dp))
        Text("%,d".format(count), color = Muted2, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun ClosablePill(label: String, onRemove: () -> Unit) {
    Surface(Modifier.bouncyClick(onClick = onRemove), shape = RoundedCornerShape(50), color = Navy) {
        Row(Modifier.padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, color = GoldSoft, style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Filled.Close, contentDescription = "Remove filter $label", tint = GoldSoft, modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * The language button at the right end of a search box ("ALL", "EN", "TE"…). It opens all languages as tiles, three in a row;
 * one tap chooses and closes. [counts]: titles per language, most first; null = all languages.
 */
@Composable
internal fun LanguageButton(chosen: String?, counts: Map<String, Int>, onChoose: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val on = chosen != null
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) RoyalGold else SolidColor(Navy.copy(alpha = 0.06f)))
            .bouncyClick { open = true }.padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(languageShort(chosen), color = if (on) NavyDeep else Navy, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Choose language", tint = if (on) NavyDeep else Navy, modifier = Modifier.size(18.dp))
    }
    if (open) RoyalDialog("Language", chosen ?: "All languages", { open = false }, dismiss = "Close") {
        (listOf<String?>(null) + counts.keys).chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { l -> LanguageTile(l ?: "All", if (l == null) counts.values.sum() else counts[l] ?: 0, l == chosen, Modifier.weight(1f)) { onChoose(l); open = false } }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun LanguageTile(name: String, count: Int, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(modifier.bouncyClick(onClick = onClick), shape = RoundedCornerShape(14.dp), color = if (on) Navy else MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, if (on) Gold else GoldSoft)) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(name, color = if (on) GoldSoft else Navy, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("%,d".format(count), color = if (on) GoldSoft else Muted2, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Titles per language, most first, for [LanguageButton]. */
internal fun languageCounts(rows: List<JSONObject>): Map<String, Int> =
    rows.map { it.clean("language").trim() }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.associate { it.key to it.value }
