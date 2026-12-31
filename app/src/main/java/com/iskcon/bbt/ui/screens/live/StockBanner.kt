package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import org.json.JSONObject

/** One symbol button of the stock banner. */
internal class BannerTool(val icon: ImageVector, val label: String, val tint: Color = GoldSoft, val enabled: Boolean = true, val whenClosed: Boolean = true, val onClick: () -> Unit)

/** Open or closed stays as the person left it until the app is closed. */
private var bannerOpen by mutableStateOf(true)

/** "SP" becomes "SP Stall"; a name that already says it, and a godown, stay as they are. */
internal fun placeTitle(place: JSONObject): String {
    val name = place.optString("name")
    return if (place.optString("kind") == "stall" && !name.contains("stall", ignoreCase = true)) "$name Stall" else name
}

/** Name of the place, its buttons as symbols and four counts. Closed, it is one thin row, so more books fit. */
@Composable
internal fun StockBanner(title: String, figures: List<Pair<String, String>>, tools: List<BannerTool>, onBack: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(NavyDeep, Navy))).padding(start = if (onBack != null) 4.dp else 16.dp, end = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to stalls", tint = GoldSoft) }
            Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            // Closed: only what is used all the time, so the name has room and Clear stock is not one slip away.
            if (!bannerOpen) tools.filter { it.whenClosed }.forEach { t ->
                IconButton(onClick = t.onClick, enabled = t.enabled, modifier = Modifier.size(42.dp)) { Icon(t.icon, contentDescription = t.label, tint = t.tint, modifier = Modifier.size(22.dp)) }
            }
            IconButton(onClick = { bannerOpen = !bannerOpen }) {
                Icon(if (bannerOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = if (bannerOpen) "Show less" else "Show more", tint = Color.White)
            }
        }
        AnimatedVisibility(bannerOpen) {
            Column(Modifier.padding(start = if (onBack != null) 12.dp else 0.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (tools.isNotEmpty()) Row(Modifier.fillMaxWidth()) {
                    tools.forEach { t ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).bouncyClick(enabled = t.enabled, onClick = t.onClick).padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                                Icon(t.icon, contentDescription = null, tint = t.tint, modifier = Modifier.size(22.dp))
                            }
                            Text(t.label, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    figures.forEach { (k, v) ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(v, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(k, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** What this person may do at [place]. Adding, clearing and the history are the super admin's. */
@Composable
internal fun stockTools(session: LiveSession, place: JSONObject?, onRefresh: () -> Unit, onAdd: () -> Unit, onClear: () -> Unit): List<BannerTool> = buildList {
    val admin = session.isSuperAdmin
    if (place != null) {
        if (admin) add(BannerTool(Icons.Filled.Add, "Add stock", Gold, !session.busy, onClick = onAdd))
        if (admin || session.isGodownKeeper) add(BannerTool(Icons.Filled.QrCodeScanner, "Scan round") { BarcodeBridge.round = place })
        if (admin) add(BannerTool(Icons.Filled.History, "History", whenClosed = false) { session.changesPlace = place.optString("id"); session.inventorySection = InventorySection.Changes })
        if (admin) add(BannerTool(Icons.Filled.DeleteSweep, "Clear stock", Color(0xFFFF9C9C), !session.busy, whenClosed = false, onClick = onClear))
    }
    // The admin has Refresh in the top bar; the godown keeper's bar has none.
    if (!admin) add(BannerTool(Icons.Filled.Refresh, "Refresh", GoldSoft, !session.busy, onClick = onRefresh))
}

/** Pale: still to scan. Dark: this title has its barcode. */
@Composable
internal fun ScanButton(done: Boolean, title: String, onClick: () -> Unit) {
    Surface(Modifier.size(44.dp).bouncyClick(onClick = onClick), shape = RoundedCornerShape(12.dp), color = if (done) Navy else Color(0xFFDFE7F3)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.QrCodeScanner, contentDescription = if (done) "Has a barcode: $title" else "Scan barcode of $title", tint = if (done) GoldSoft else Color(0xFF6C83A6), modifier = Modifier.size(24.dp))
        }
    }
}

/** A title that is already done: its barcodes, take a wrong one off, or scan one more. */
@Composable
internal fun BarcodeDialog(session: LiveSession, row: JSONObject, run: (suspend () -> Unit) -> Unit, onScan: () -> Unit, onClose: () -> Unit) {
    BarcodeBridge.linked // draws again after a change
    val codes = row.optJSONArray("barcodes")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    val isbn = row.optString("isbn").takeIf { it.isNotBlank() && it != "null" }
    RoyalDialog(row.optString("language"), row.optString("title"), onClose, "Scan another", confirmEnabled = !session.busy, onConfirm = onScan, dismiss = "Close") {
        codes.forEach { c ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(c, color = Navy, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(enabled = !session.busy, onClick = { run { unlinkBarcode(session, c); if (codes.size == 1 && isbn == null) onClose() } }) { Text("Remove", color = Danger) }
            }
        }
        if (isbn != null) Muted("ISBN $isbn (from the catalogue)")
        if (session.message.isNotEmpty()) Text(session.message, color = Danger, style = MaterialTheme.typography.bodySmall)
    }
}
