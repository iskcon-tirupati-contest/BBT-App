package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.NavyMid
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.SaffronDeep

/** Gold lotus mark drawn in code (no image asset needed). */
@Composable
fun LotusEmblem(modifier: Modifier = Modifier, color: Color = Gold) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        fun petal(baseX: Float, tipX: Float, tipY: Float, spread: Float) = Path().apply {
            moveTo(baseX, h * 0.78f)
            quadraticTo(baseX - spread, h * 0.45f, tipX, tipY)
            quadraticTo(baseX + spread, h * 0.45f, baseX, h * 0.78f)
            close()
        }
        val stroke = Stroke(width = w * 0.05f)
        drawPath(petal(w * 0.38f, 0f, h * 0.50f, w * 0.12f), color, style = stroke)
        drawPath(petal(w * 0.62f, w, h * 0.50f, w * 0.12f), color, style = stroke)
        drawPath(petal(w * 0.43f, w * 0.15f, h * 0.22f, w * 0.15f), color, style = stroke)
        drawPath(petal(w * 0.57f, w * 0.85f, h * 0.22f, w * 0.15f), color, style = stroke)
        drawPath(petal(w * 0.5f, w * 0.5f, h * 0.04f, w * 0.17f), color.copy(alpha = 0.35f))
        drawPath(petal(w * 0.5f, w * 0.5f, h * 0.04f, w * 0.17f), color, style = stroke)
        drawPath(Path().apply { moveTo(w * 0.06f, h * 0.84f); quadraticTo(w / 2, h * 1.02f, w * 0.94f, h * 0.84f) }, color, style = stroke)
    }
}

/** Faint concentric gold rings behind headers: a quiet temple-mandala texture. */
@Composable
private fun MandalaBackdrop(modifier: Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width * 0.92f, size.height * 0.12f)
        for (i in 1..6) drawCircle(Gold.copy(alpha = 0.08f), radius = size.minDimension * 0.18f * i, center = c, style = Stroke(1.2f))
        val c2 = Offset(size.width * 0.04f, size.height * 1.05f)
        for (i in 1..4) drawCircle(Gold.copy(alpha = 0.06f), radius = size.minDimension * 0.22f * i, center = c2, style = Stroke(1.2f))
    }
}

private val goldRule = Brush.horizontalGradient(listOf(Color.Transparent, Gold, Color.Transparent))

/** Large navy header for the seller home: lotus, BBT lock-up and "Book Distribution POS" between gold rules. */
@Composable
fun RoyalHeader(trailing: @Composable RowScope.() -> Unit = {}) {
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(NavyDeep, Navy, NavyMid)))) {
        MandalaBackdrop(Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    LotusEmblem(Modifier.size(58.dp))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("BBT", color = Color.White, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 38.sp)
                        Text("Bhaktivedanta Book Trust", color = GoldSoft, style = MaterialTheme.typography.bodySmall)
                        Text("ISKCON TIRUPATI", color = GoldSoft.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall, letterSpacing = 2.sp)
                    }
                }
                trailing()
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(44.dp).height(1.dp).background(Gold))
                Text("Book Distribution POS", color = Color.White.copy(alpha = 0.92f), fontFamily = FontFamily.Serif, letterSpacing = 2.sp, style = MaterialTheme.typography.titleMedium)
                Box(Modifier.width(44.dp).height(1.dp).background(Gold))
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(goldRule))
    }
}

/** Big menu card: saffron icon tile, title, subtitle and a chevron. */
@Composable
fun NavCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().bouncyClick(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(0.5.dp, GoldSoft),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Saffron, SaffronDeep))), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = Navy)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Navy)
        }
    }
}

/** Large figure tile with a soft wave (Today's sales, Books sold). */
@Composable
fun StatTile(label: String, value: String, icon: ImageVector, accent: Color, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(0.5.dp, GoldSoft), elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)) {
        Box {
            Canvas(Modifier.matchParentSize()) {
                val p = Path().apply {
                    moveTo(0f, size.height); lineTo(0f, size.height * 0.8f)
                    cubicTo(size.width * 0.35f, size.height * 0.6f, size.width * 0.6f, size.height * 0.95f, size.width, size.height * 0.45f)
                    lineTo(size.width, size.height); close()
                }
                drawPath(p, accent.copy(alpha = 0.12f))
            }
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                }
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.headlineSmall, color = Navy, maxLines = 1)
            }
        }
    }
}

/** Pill chip: solid saffron when selected, white with a gold edge otherwise. */
@Composable
fun RoyalChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) SaffronDeep else Color.White,
        border = if (selected) null else BorderStroke(0.8.dp, GoldSoft),
        shadowElevation = if (selected) 2.dp else 0.dp
    ) {
        Text(text, color = if (selected) Color.White else Navy, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
    }
}

/** Big saffron gradient action button ("Complete Sale (₹950)"). */
@Composable
fun SaffronButton(text: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = Icons.Filled.CheckCircle) {
    Box(
        modifier.bouncyClick(enabled = enabled, onClick = onClick)
            .fillMaxWidth().height(56.dp)
            .shadow(if (enabled) 6.dp else 0.dp, RoundedCornerShape(16.dp), ambientColor = SaffronDeep, spotColor = SaffronDeep)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (enabled) Brush.horizontalGradient(listOf(Saffron, SaffronDeep))
                else Brush.horizontalGradient(listOf(Color(0xFFD8CDBD), Color(0xFFCBBFAE)))
            )
            .then(if (enabled) Modifier.shine(periodMs = 4200, alpha = 0.18f) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (icon != null) Icon(icon, contentDescription = null, tint = Color.White)
            Text(text, color = Color.White, style = MaterialTheme.typography.titleLarge)
        }
    }
}

/** Seller bottom bar: Home · Sell · (raised Scan) · Stock · Performance. */
@Composable
fun RoyalNavBar(selected: LiveTab, cartCount: Int, onSelect: (LiveTab) -> Unit, onScan: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(86.dp)) {
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(68.dp),
            color = Color.White, shadowElevation = 12.dp,
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
        ) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                NavItem(Icons.Filled.Home, "Home", selected == LiveTab.Home, 0) { onSelect(LiveTab.Home) }
                NavItem(Icons.Filled.ShoppingCart, "Sell", selected == LiveTab.Sell, cartCount) { onSelect(LiveTab.Sell) }
                Spacer(Modifier.weight(1f))
                NavItem(Icons.Filled.Inventory2, "Stock", selected == LiveTab.Stock, 0) { onSelect(LiveTab.Stock) }
                NavItem(Icons.Filled.BarChart, "Performance", selected == LiveTab.Reports, 0) { onSelect(LiveTab.Reports) }
            }
        }
        Box(
            Modifier.align(Alignment.TopCenter).size(66.dp).shadow(10.dp, CircleShape).clip(CircleShape)
                .background(Brush.verticalGradient(listOf(Saffron, SaffronDeep)))
                .border(3.dp, Color.White, CircleShape)
                .clickable(onClick = onScan),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan book", tint = Color.White, modifier = Modifier.size(28.dp))
                Text("Scan", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun RowScope.NavItem(icon: ImageVector, label: String, selected: Boolean, badge: Int, onClick: () -> Unit) {
    val tint = if (selected) SaffronDeep else Navy.copy(alpha = 0.75f)
    Column(
        Modifier.weight(1f).fillMaxHeight().clickable(onClick = onClick).padding(top = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
            if (badge > 0) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 9.dp, y = (-6).dp).size(18.dp).clip(CircleShape).background(SaffronDeep),
                contentAlignment = Alignment.Center
            ) { Text(if (badge > 99) "99" else "$badge", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
        }
        Text(label, color = tint, style = MaterialTheme.typography.labelSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
        if (selected) Box(Modifier.padding(top = 3.dp).width(26.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(SaffronDeep))
    }
}
