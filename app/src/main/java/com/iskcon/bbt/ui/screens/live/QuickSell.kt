package com.iskcon.bbt.ui.screens.live

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ink
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Quick Sell: tap the book, tap how it was paid. Tiles stand still while people sell; nothing here waits for the server.

internal const val TOP_TAB = ""
private const val TOP_COUNT = 12
/** The biggest letters (14 down to 9) at which the longest word still fits across a tile. */
@Composable
private fun titleSize(title: String): Int {
    val c = LocalConfiguration.current
    return remember(title, c.screenWidthDp, c.fontScale) {
        val room = ((c.screenWidthDp - 36) / 3f - 16) / c.fontScale
        val widest = title.split(' ', '-', '/').maxOf { w -> w.sumOf { if (it.isUpperCase()) 0.76 else if (it.code > 0x900) 0.8 else 0.59 } }.coerceAtLeast(1.0)
        (room / widest).toInt().coerceIn(9, if (title.length > 34) 12 else 14)
    }
}

private val TILE_HEIGHT = 136.dp

private fun JSONObject.bookId() = optString("book_id")

/** What the seller asks for a book: the maximum price when there is one. */
internal fun tilePricePaise(row: JSONObject): Int = maxPricePaise(row).takeIf { it > 0 } ?: effectivePricePaise(row)

/** Bags and other things that are not in a language. */
internal fun tabName(language: String): String = language.trim().takeIf { it.isNotEmpty() && it != "null" && !it.equals("Unspecified", true) } ?: "Bags"

/**
 * This stall's books, best sellers first. The order comes from the server (worked out from sales up to yesterday) and is
 * kept still: it changes only on a new day, when the admin changes what is on top, or when a sold-out book arrives.
 */
internal fun sellRows(session: LiveSession): List<JSONObject> {
    val rows = session.stallStock
    val here = rows.filter { it.optInt("quantity") > 0 }.map { it.bookId() }.toSet()
    val key = session.stallId + todayIst() + rows.filter { it.optBoolean("pinned") }.map { it.bookId() }.sorted().joinToString()
    val known = session.sellOrder?.takeIf { it.key == key }
    val order = if (known != null && known.inStock.containsAll(here)) known else {
        val inStock = here + known?.inStock.orEmpty()
        SellOrder(key, rows.sortedWith(compareBy({ it.bookId() !in inStock }, { it.optInt("sell_rank", Int.MAX_VALUE) }, { it.optString("title") }, { it.optString("language") })).map { it.bookId() }, inStock)
            .also { session.sellOrder = it }
    }
    val place = order.ids.withIndex().associate { it.value to it.index }
    return rows.sortedBy { place[it.bookId()] ?: Int.MAX_VALUE }
}

/** Language tabs, the language this stall sells most first; Bags at the end. */
internal fun sellTabs(rows: List<JSONObject>): List<String> = rows.groupBy { tabName(it.optString("language")) }.entries
    .sortedWith(compareBy<Map.Entry<String, List<JSONObject>>> { it.key == "Bags" }.thenByDescending { e -> e.value.sumOf { it.optDouble("per_day", 0.0) } }.thenByDescending { it.value.size }.thenBy { it.key })
    .map { it.key }

// ---------------------------------------------------------------- header and tabs

@Composable
internal fun SellHeader(stall: String, toSend: String, query: String, onQuery: (String) -> Unit, onSubmit: (String) -> Unit, onScan: () -> Unit, onError: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Navy).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Without network the news stands here: a banner would push the books down under the seller's finger.
        Column(Modifier.widthIn(max = 84.dp)) {
            if (stall.isNotEmpty()) Text(stall, color = Color.White, fontSize = if (stall.length > 8) 14.sp else 19.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, maxLines = if (toSend.isEmpty()) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (toSend.isNotEmpty()) Text(toSend, color = Color(0xFFF2C14E), fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        }
        ScanInput(query, onQuery, onSubmit, "Find a book", onError, Modifier.weight(1f), onCamera = onScan, scanLabel = "Scan")
    }
}

@Composable
internal fun SellTabs(tabs: List<String>, selected: String, onSelect: (String) -> Unit) {
    Surface(color = Color.White, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
            (listOf(TOP_TAB) + tabs).forEach { t ->
                val on = t == selected
                Box(
                    Modifier.height(48.dp).clickable { onSelect(t) }.drawBehind {
                        if (on) drawLine(Saffron, Offset(0f, size.height - 1.5.dp.toPx()), Offset(size.width, size.height - 1.5.dp.toPx()), 3.dp.toPx())
                    }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) { Text(if (t == TOP_TAB) "Top 12" else t, color = if (on) Navy else Muted2, fontSize = 16.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium) }
            }
        }
    }
}

// ---------------------------------------------------------------- tiles

private val tileColours = listOf(
    0xFFA03A1A, 0xFF13294B, 0xFF1D6A6E, 0xFF1F4D36, 0xFF2D578C, 0xFF4A2463, 0xFF7A4A0E, 0xFF8A2F45, 0xFF4A5568, 0xFF5B6112
).map { Color(it) }

/** One title has one colour in every language; the strip below tells the language. 1183 keeps the best sellers of SP apart. */
private fun tileColour(title: String) = tileColours[((title.uppercase().filter { it.isLetterOrDigit() }.hashCode() * 1183) ushr 16) % tileColours.size]

private val TAIL = Regex("""\s*\((?![^)]*(\d|BIG|SMALL|HARD|SOFT|VOL))[^)]*\)\s*$""", RegexOption.IGNORE_CASE)

/** What a seller needs to read: long titles lose "- The Supreme Personality…" and "(CBG)"; BIG, SMALL and volumes stay. */
internal fun tileTitle(title: String): String {
    val t = title.trim()
    if (t.length <= 30) return t
    val cut = t.replace(TAIL, "")
    return if (cut.length > 34 && " - " in cut) cut.substringBefore(" - ") else cut
}

internal fun languageStrip(language: String): Color = when (language.trim().lowercase()) {
    "telugu" -> Color(0xFFF3DDA8); "english" -> Color.White; "marathi" -> Color(0xFFFFD0B0); "kannada" -> Color(0xFFCFE8D6); "hindi" -> Color(0xFFD3E4F7)
    else -> Color(0xFFE3E0F2)
}

@Composable
internal fun SellGrid(session: LiveSession, rows: List<JSONObject>, tabs: List<String>, tab: String, query: String, bottomSpace: androidx.compose.ui.unit.Dp, onAdd: (JSONObject) -> Unit) {
    val words = query.trim().split(' ').filter { it.isNotEmpty() }
    val shown = when {
        words.isNotEmpty() -> rows.filter { r -> listOf("title", "language", "sku", "isbn").joinToString(" ") { r.optString(it) }.let { s -> words.all { w -> s.contains(w, ignoreCase = true) } } }
        tab == TOP_TAB -> rows.take(TOP_COUNT)
        else -> rows.filter { tabName(it.optString("language")) == tab }
    }
    val inCart = session.cart.associate { it.bookId to it.quantity }
    key(tab, words.isEmpty()) {
        LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.fillMaxSize(), state = rememberLazyGridState(),
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 12.dp + bottomSpace),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (shown.isEmpty()) item(span = { GridItemSpan(3) }) {
                RoyalEmpty(Icons.AutoMirrored.Filled.MenuBook, if (rows.isEmpty()) "No books at this stall yet" else if (words.isNotEmpty()) "No book here matches \"${query.trim()}\"" else "No books in ${tabs.firstOrNull { it == tab } ?: "this list"}")
            }
            items(shown, key = { it.bookId() }) { row -> SellTile(session, row, inCart[row.bookId()] ?: 0) { onAdd(row) } }
        }
    }
}

@Composable
private fun SellTile(session: LiveSession, row: JSONObject, count: Int, onAdd: () -> Unit) {
    val title = row.optString("title")
    val language = row.optString("language")
    val price = tilePricePaise(row)
    val left = row.optInt("quantity") - count
    val off = price <= 0 || (left <= 0 && count == 0)
    val cover = rememberCover(row.optString("cover_id"), session.token, small = true)
    val shape = RoundedCornerShape(10.dp)
    val label = "$title, ${tabName(language)}, ${if (price > 0) formatRupees(price) else "no price"}, $left left" + if (count > 0) ", $count in this sale" else ""
    Box(
        Modifier.fillMaxWidth().height(TILE_HEIGHT).graphicsLayer { alpha = if (off) 0.45f else 1f }.clip(shape).background(Color.White)
            .border(if (count > 0) 2.5.dp else 0.8.dp, if (count > 0) Saffron else Color(0x22000000), shape)
            .clickable(onClick = onAdd).semantics(mergeDescendants = true) { contentDescription = label }
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().weight(1f).background(tileColour(title))) {
                if (cover != null) {
                    Image(cover, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xB3000000), 0.45f to Color(0x33000000), 1f to Color(0xB3000000))))
                } else Canvas(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(42.dp)) { motif(title) }
                // A long word is set smaller instead of being broken in the middle.
                val name = tileTitle(title)
                val size = titleSize(name)
                Text(name.replace("-", "-\u200B"), color = Color.White, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size + 3).sp,
                    maxLines = if (size < 13) 4 else 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp, end = 6.dp, top = 7.dp))
                Text(if (price > 0) formatRupees(price) else "No price", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 5.dp))
            }
            Row(Modifier.fillMaxWidth().height(27.dp).background(languageStrip(language)).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tabName(language), color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(if (left > 0) "$left left" else "none", color = if (left in 1..3 || left <= 0) Danger else Ink, fontSize = 12.sp, maxLines = 1, fontWeight = if (left <= 3) FontWeight.Bold else FontWeight.Normal)
            }
        }
        if (count > 0) Box(
            Modifier.align(Alignment.BottomEnd).padding(end = 7.dp, bottom = 33.dp).size(40.dp).clip(CircleShape).background(Saffron).border(2.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center
        ) { Text("$count", color = Ink, fontSize = if (count > 99) 14.sp else 19.sp, fontWeight = FontWeight.ExtraBold) }
    }
}

/** A small drawing that helps the eye find a title that has no cover photo yet. */
private fun DrawScope.motif(title: String) {
    val t = title.lowercase()
    val line = GoldSoft.copy(alpha = 0.8f)
    val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)
    val w = stroke.width
    val r = size.minDimension / 2
    val c = center
    fun ray(angle: Double, from: Float, to: Float) = drawLine(line, Offset(c.x + cos(angle).toFloat() * from, c.y + sin(angle).toFloat() * from), Offset(c.x + cos(angle).toFloat() * to, c.y + sin(angle).toFloat() * to), w, StrokeCap.Round)
    when {
        "gita" in t || "bharat" in t || " bg " in t || " mb " in t -> { // wheel
            drawCircle(line, r * 0.86f, c, style = stroke); drawCircle(line, r * 0.22f, c, style = stroke)
            for (i in 0 until 8) ray(i * PI / 4, r * 0.22f, r * 0.86f)
        }
        "ramaya" in t -> { // bow and arrow
            drawArc(line, -90f, 180f, false, Offset(c.x - r * 0.9f, c.y - r * 0.85f), Size(r * 1.3f, r * 1.7f), style = stroke)
            drawLine(line, Offset(c.x - r * 0.25f, c.y - r * 0.85f), Offset(c.x - r * 0.25f, c.y + r * 0.85f), w, StrokeCap.Round)
            drawLine(line, Offset(c.x - r * 0.8f, c.y), Offset(c.x + r * 0.85f, c.y), w, StrokeCap.Round)
            drawLine(line, Offset(c.x + r * 0.85f, c.y), Offset(c.x + r * 0.55f, c.y - r * 0.25f), w, StrokeCap.Round)
            drawLine(line, Offset(c.x + r * 0.85f, c.y), Offset(c.x + r * 0.55f, c.y + r * 0.25f), w, StrokeCap.Round)
        }
        "bhagavat" in t || "canto" in t || "vedic" in t -> { // open book
            val p = Path().apply {
                moveTo(c.x, c.y - r * 0.5f); quadraticBezierTo(c.x - r * 0.45f, c.y - r * 0.85f, c.x - r * 0.9f, c.y - r * 0.55f); lineTo(c.x - r * 0.9f, c.y + r * 0.6f)
                quadraticBezierTo(c.x - r * 0.45f, c.y + r * 0.35f, c.x, c.y + r * 0.7f); quadraticBezierTo(c.x + r * 0.45f, c.y + r * 0.35f, c.x + r * 0.9f, c.y + r * 0.6f)
                lineTo(c.x + r * 0.9f, c.y - r * 0.55f); quadraticBezierTo(c.x + r * 0.45f, c.y - r * 0.85f, c.x, c.y - r * 0.5f); lineTo(c.x, c.y + r * 0.7f)
            }
            drawPath(p, line, style = stroke)
        }
        "krishna" in t || "krsna" in t -> { // peacock feather
            drawOval(line, Offset(c.x - r * 0.15f, c.y - r * 0.9f), Size(r * 0.9f, r * 1.15f), style = stroke)
            drawCircle(line, r * 0.2f, Offset(c.x + r * 0.3f, c.y - r * 0.3f), style = stroke)
            drawLine(line, Offset(c.x + r * 0.15f, c.y + r * 0.22f), Offset(c.x - r * 0.55f, c.y + r * 0.9f), w, StrokeCap.Round)
        }
        "self" in t || "happ" in t || "chant" in t || "yoga" in t || "life" in t -> { // lotus
            for (a in listOf(-0.95, -0.5, 0.0, 0.5, 0.95)) {
                val tip = Offset(c.x + sin(a).toFloat() * r * 0.95f, c.y + r * 0.45f - cos(a).toFloat() * r * 1.1f); val base = Offset(c.x, c.y + r * 0.5f)
                val side = Offset(cos(a).toFloat() * r * 0.24f, sin(a).toFloat() * r * 0.24f); val mid = Offset((tip.x + base.x) / 2, (tip.y + base.y) / 2)
                drawPath(Path().apply { moveTo(base.x, base.y); quadraticBezierTo(mid.x - side.x, mid.y - side.y, tip.x, tip.y); quadraticBezierTo(mid.x + side.x, mid.y + side.y, base.x, base.y) }, line, style = stroke)
            }
        }
        else -> { drawCircle(line, r * 0.42f, c, style = stroke); for (i in 0 until 8) ray(i * PI / 4, r * 0.64f, r * 0.9f) } // sun
    }
}

// ---------------------------------------------------------------- pay bar and strips

@Composable
private fun QtyButtons(line: CartLine, session: LiveSession, size: androidx.compose.ui.unit.Dp = 46.dp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SquareButton(Icons.Filled.Remove, "One less of ${line.title}", size) { changeQty(session, line.bookId, -1) }
        Text("${line.quantity}", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.width(38.dp))
        SquareButton(Icons.Filled.Add, "One more of ${line.title}", size, line.quantity + session.offerQty(line.bookId) < line.stockQty) { changeQty(session, line.bookId, 1) }
    }
}

@Composable
private fun SquareButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, size: androidx.compose.ui.unit.Dp, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(10.dp), color = Color.White, border = BorderStroke(1.2.dp, Color(0xFFB9C1CF)), modifier = Modifier.size(size)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = label, tint = if (enabled) Navy else Color(0xFFC3C8D2)) }
    }
}

internal fun changeQty(session: LiveSession, bookId: String, by: Int) {
    val i = session.cart.indexOfFirst { it.bookId == bookId }
    if (i < 0) return
    val l = session.cart[i]
    val n = l.quantity + by
    if (n <= 0) session.cart.removeAt(i) else if (by < 0 || n + session.offerQty(bookId) <= l.stockQty) session.cart[i] = l.copy(quantity = n)
}

/** Takes the menu's place while there are books in the sale: the last book with − and +, the total, and the three ways to pay. */
@Composable
internal fun PayBar(session: LiveSession, lastBook: String, online: Boolean, offline: Boolean, onMore: () -> Unit, onPay: (PayMode) -> Unit) {
    val line = session.cart.firstOrNull { it.bookId == lastBook } ?: session.cart.lastOrNull() ?: return
    val books = session.cart.sumOf { it.quantity }
    Surface(color = Color.White, shadowElevation = 12.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(line.title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${tabName(line.language)}, ${formatRupees(line.pricePaise)} each", color = Muted2, fontSize = 13.sp, maxLines = 1)
                }
                QtyButtons(line, session)
            }
            Row(Modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Surface(onClick = onMore, shape = RoundedCornerShape(12.dp), color = Color.White, border = BorderStroke(1.2.dp, Color(0xFFB9C1CF)), modifier = Modifier.weight(1.3f).fillMaxHeight()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(formatRupees(session.cartEstimatePaise), color = Ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        Text("$books ${if (books == 1) "book" else "books"}, more", color = Ink, fontSize = 12.sp, maxLines = 1)
                    }
                }
                PayButton("Cash", Success, Color.White, true, Modifier.weight(1f)) { onPay(PayMode.Cash) }
                PayButton("Online", Navy, Color.White, online, Modifier.weight(1f)) { onPay(PayMode.Upi) }
                PayButton("Offline", Saffron, Ink, offline, Modifier.weight(1f)) { onPay(PayMode.Offline) }
            }
        }
    }
}

/** A way to pay that cannot be used now looks grey but still answers why when tapped. */
@Composable
private fun PayButton(text: String, color: Color, ink: Color, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(12.dp), color = if (on) color else Color(0xFFE4E2DC), modifier = modifier.fillMaxHeight()) {
        Box(contentAlignment = Alignment.Center) { Text(text, color = if (on) ink else Muted2, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
    }
}

/** "Gave ₹900: return ₹50." for the notes a customer is likely to hand over. */
internal fun changeHint(duePaise: Long): String {
    val due = (duePaise + 99) / 100
    return listOf(100L, 500L, 1000L).map { (due / it + 1) * it }.distinct().sorted().take(2)
        .joinToString(" ") { "Gave ${formatRupees(it * 100)}: return ${formatRupees(it * 100 - duePaise)}." }
}

@Composable
internal fun SavedStrip(sale: SavedSale, canUndo: Boolean, sent: Boolean, onUndo: () -> Unit, onReceipt: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Success).padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text("${formatRupees(sale.totalPaise)} ${sale.how}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (sale.cashPaise > 0) Text(changeHint(sale.cashPaise), color = Color.White, fontSize = 14.sp, lineHeight = 18.sp)
        }
        if (sent || sale.cart.phone.isNotEmpty()) StripButton("Receipt", onReceipt)
        if (canUndo) StripButton("Undo", onUndo)
    }
}

@Composable
private fun StripButton(text: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(10.dp), color = Color.White, modifier = Modifier.height(46.dp)) {
        Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text(text, color = Success, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
internal fun ProblemStrip(text: String) {
    Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth().background(Danger).padding(horizontal = 14.dp, vertical = 12.dp))
}

// ---------------------------------------------------------------- "This sale"

/** Everything that most customers do not need: other books' quantities, discount, free gifts, mobile number, cash + online. */
@Composable
internal fun SaleSheet(session: LiveSession, open: Boolean, canMix: Boolean, canEmi: Boolean, onClose: () -> Unit, onScanGift: () -> Unit, onPay: (PayMode) -> Unit) {
    BackHandler(enabled = open) { onClose() }
    AnimatedVisibility(open, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(remember { MutableInteractionSource() }, null, onClick = onClose))
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(open, enter = slideInVertically(tween(200)) { it }, exit = slideOutVertically(tween(160)) { it }) {
            Surface(color = Color.White, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp), modifier = Modifier.fillMaxWidth().padding(top = 40.dp)) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("This sale", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton(onClick = onClose) { Text("Close", color = Ink, fontWeight = FontWeight.Bold) }
                    }
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        session.cart.toList().forEach { SaleLine(session, it) }
                        DiscountRow(session)
                        if (session.offerPoolPaise > 0) OffersCard(session, onScanGift)
                        CustomerMobile(session)
                        if (session.donationPaise > 0) Muted("The total includes a donation of ${formatRupees(session.donationPaise)}: the part above the lowest price.")
                    }
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SheetButton("Cash + online", false, Modifier.weight(1f), canMix) { onPay(PayMode.Mixed) }
                        SheetButton("Done, ${formatRupees(session.cartEstimatePaise)}", true, Modifier.weight(1f), onClick = onClose)
                    }
                    if (canEmi) SheetButton("EMI (card)", false, Modifier.fillMaxWidth().padding(top = 8.dp)) { onPay(PayMode.Emi) }
                    TextButton(onClick = { session.clearCart(); onClose() }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Clear this sale", color = Danger, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
private fun SheetButton(text: String, solid: Boolean, modifier: Modifier, on: Boolean = true, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = on, shape = RoundedCornerShape(12.dp), color = if (solid) Navy else Color.White, border = BorderStroke(1.2.dp, if (on) Navy else Color(0xFFC3C8D2)), modifier = modifier.height(52.dp)) {
        Box(contentAlignment = Alignment.Center) { Text(text, color = if (solid) Color.White else if (on) Ink else Color(0xFFA9AEB9), fontSize = 16.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun SaleLine(session: LiveSession, line: CartLine) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(line.title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${tabName(line.language)}, ${formatRupees(line.pricePaise)}", color = Muted2, fontSize = 13.sp)
            if (line.hasRange) Text(
                if (line.useMax) "Give for ${formatRupees(line.minPaise)}" else "Back to ${formatRupees(line.maxPaise)}", color = SaffronDeep, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                    val i = session.cart.indexOfFirst { it.bookId == line.bookId }
                    if (i >= 0) session.cart[i] = session.cart[i].copy(useMax = !line.useMax)
                }.padding(vertical = 5.dp)
            )
        }
        QtyButtons(line, session, 44.dp)
    }
}

/** None, 5%, 10%… up to what this person may give, or an amount in rupees. */
@Composable
private fun DiscountRow(session: LiveSession) {
    if (session.discountMaxPct <= 0) return
    var typing by remember { mutableStateOf(session.discountPct == 0 && session.discountPaise > 0) }
    var text by remember { mutableStateOf(if (session.discountPaise > 0) "${session.discountPaise / 100}" else "") }
    val limit = session.cartGrossPaise * session.discountMaxPct / 100
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Discount" + if (session.cartDiscountPaise > 0) ": ${formatRupees(session.cartDiscountPaise)} off" else "", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf(0) + listOf(5, 10, 15, 20, 25, 50).filter { it <= session.discountMaxPct }).forEach { p ->
                RoyalToggle(if (p == 0) "None" else "$p%", !typing && session.discountPct == p) { typing = false; text = ""; session.discountPaise = 0; session.discountPct = p }
            }
            RoyalToggle("₹ amount", typing) { typing = true; session.discountPct = 0 }
        }
        if (typing) {
            val tooMuch = (text.toLongOrNull() ?: 0L) * 100 > limit
            OutlinedTextField(
                text, { v -> text = v.filter { it.isDigit() }.take(6); val d = (text.toLongOrNull() ?: 0L) * 100; session.discountPaise = if (d <= limit) d else 0 },
                label = { Text("Discount in ₹") }, singleLine = true, isError = tooMuch, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                supportingText = { Text(if (tooMuch) "You can give up to ${formatRupees(limit)}" else "Up to ${formatRupees(limit)}", color = if (tooMuch) Danger else Muted2) }
            )
        }
    }
}

@Composable
private fun CustomerMobile(session: LiveSession) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Customer mobile, only if they want a receipt", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            session.customerPhone, { v -> session.customerPhone = v.filter { it.isDigit() }.let { d -> if (d.length == 12 && d.startsWith("91")) d.drop(2) else d.take(10) } },
            prefix = { Text("+91 ") }, singleLine = true, isError = !session.customerPhoneOk, shape = RoundedCornerShape(10.dp),
            supportingText = if (session.customerPhoneOk) null else ({ Text("Enter all 10 digits, or leave it empty", color = Danger) }),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth()
        )
    }
}
