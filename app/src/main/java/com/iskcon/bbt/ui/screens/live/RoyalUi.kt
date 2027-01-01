package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iskcon.bbt.R
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.NavyMid
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.SaffronDeep
import com.iskcon.bbt.ui.theme.SaffronSoft

/** The BBT emblem (res/drawable/bbt_mark.xml), used wherever the app shows its logo. */
@Composable
fun BbtEmblem(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.bbt_mark), contentDescription = "BBT", modifier = modifier)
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

/** Big saffron gradient action button ("Complete Sale (₹950)"). While [busy] it keeps its place and colour and shows a spinner. */
@Composable
fun SaffronButton(
    text: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = Icons.Filled.CheckCircle,
    height: Dp = 56.dp, busy: Boolean = false
) {
    Box(
        modifier.bouncyClick(enabled = enabled && !busy, onClick = onClick)
            .fillMaxWidth().height(height)
            .shadow(if (enabled) 6.dp else 0.dp, RoundedCornerShape(16.dp), ambientColor = SaffronDeep, spotColor = SaffronDeep)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (enabled) Brush.horizontalGradient(listOf(Saffron, SaffronDeep))
                else Brush.horizontalGradient(listOf(Color(0xFFD8CDBD), Color(0xFFCBBFAE)))
            )
            .then(if (enabled) Modifier.shine(periodMs = 4200, alpha = 0.18f) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (icon != null) Icon(icon, contentDescription = null, tint = Color.White)
            Text(text, color = Color.White, style = if (height < 52.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
        }
    }
}

/** Seller bottom bar: Sell, Bills, Stock, My Profile. */
@Composable
fun RoyalNavBar(selected: LiveTab, toCheck: Int, unread: Int, onSelect: (LiveTab) -> Unit) {
    Surface(Modifier.fillMaxWidth().height(68.dp), color = Color.White, shadowElevation = 14.dp) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            NavItem(Icons.Filled.ShoppingCart, "Sell", selected == LiveTab.Sell, 0) { onSelect(LiveTab.Sell) }
            NavItem(Icons.AutoMirrored.Filled.ReceiptLong, "Bills", selected == LiveTab.Bills, 0) { onSelect(LiveTab.Bills) }
            NavItem(Icons.Filled.Inventory2, "Stock", selected == LiveTab.Stock, toCheck) { onSelect(LiveTab.Stock) }
            NavItem(Icons.Filled.Person, "My Profile", selected == LiveTab.Me, unread) { onSelect(LiveTab.Me) }
        }
    }
}

@Composable
private fun RowScope.NavItem(icon: ImageVector, label: String, selected: Boolean, badge: Int, dimmed: Boolean = false, onClick: () -> Unit) {
    val tint by animateColorAsState(if (dimmed) Navy.copy(alpha = 0.25f) else if (selected) SaffronDeep else Navy.copy(alpha = 0.6f), tween(250), label = "tint")
    val lift by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow), label = "lift")
    val badgeScale by animateFloatAsState(if (badge > 0) 1f else 0f, spring(dampingRatio = 0.4f), label = "badge")
    Column(
        Modifier.weight(1f).fillMaxHeight().bouncyClick(onClick = onClick).padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.graphicsLayer { translationY = -3.dp.toPx() * lift; scaleX = 1f + 0.12f * lift; scaleY = 1f + 0.12f * lift }
                .clip(RoundedCornerShape(50))
                .background(SaffronSoft.copy(alpha = 0.9f * lift))
                .padding(horizontal = 14.dp, vertical = 3.dp)
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
            if (badge > 0) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-5).dp).graphicsLayer { scaleX = badgeScale; scaleY = badgeScale }
                    .size(18.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Saffron, SaffronDeep))),
                contentAlignment = Alignment.Center
            ) { Text(if (badge > 99) "99" else "$badge", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
        }
        Text(label, color = tint, style = MaterialTheme.typography.labelSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
    }
}

/** Paytm-style shortcut: round gradient icon with a label under it. */
@Composable
fun QuickAction(icon: ImageVector, label: String, colors: List<Color>, modifier: Modifier = Modifier, badge: String? = null, onClick: () -> Unit) {
    Column(modifier.bouncyClick(onClick = onClick).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            Box(
                Modifier.size(56.dp).shadow(5.dp, RoundedCornerShape(18.dp), ambientColor = colors.last(), spotColor = colors.last())
                    .clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(colors)),
                contentAlignment = Alignment.Center
            ) { Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp)) }
            if (badge != null) Surface(
                Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp),
                color = Danger, shape = RoundedCornerShape(50), border = BorderStroke(1.5.dp, Color.White)
            ) { Text(badge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)) }
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Rows of [QuickAction]s, [perRow] across. */
@Composable
fun QuickActionGrid(perRow: Int = 4, items: List<@Composable (Modifier) -> Unit>) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items.chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { it(Modifier.weight(1f)) }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Section heading with a small saffron bar and an optional trailing action. */
@Composable
fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(Brush.verticalGradient(listOf(Saffron, Gold))))
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = Navy, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action != null) Text(action, color = SaffronDeep, style = MaterialTheme.typography.labelLarge, modifier = Modifier.bouncyClick(onClick = onAction).padding(4.dp))
    }
}
