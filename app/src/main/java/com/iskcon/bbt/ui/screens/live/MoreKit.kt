package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Success

/*
 * The More kit: one visual language for Books, Staff, Payroll, Stalls and Profile.
 * Slim navy hero cards with a slow shine and counting figures, gold action pills, a search pill,
 * a sliding segmented switch, serif panels with a gold rule, gold-ticked toggle chips,
 * a save bar that rises when something changed, and a premium dialog that springs in.
 */

internal val RoyalGold = Brush.verticalGradient(listOf(Color(0xFFFFD976), Color(0xFFF5B83D), Color(0xFFE09A1F)))
internal val RoyalNavy = Brush.linearGradient(listOf(NavyDeep, Navy, Color(0xFF2B4C80)))

/** One small figure on a hero card: a counting number and a short label ("G", "active", "pinned"). */
internal data class HeroFigure(val value: Long, val label: String, val text: String? = null)

/** Slim navy hero: a small caps kicker, a big counting number with its unit, an optional gold action, and a line of figures. */
@Composable
internal fun MoreHero(
    kicker: String,
    value: Long,
    unit: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    actionIcon: ImageVector? = null,
    onAction: () -> Unit = {},
    figures: List<HeroFigure> = emptyList(),
    note: String? = null
) {
    Box(
        modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(20.dp), ambientColor = NavyDeep, spotColor = NavyDeep)
            .clip(RoundedCornerShape(20.dp)).background(RoyalNavy).shine(periodMs = 5200, alpha = 0.12f)
    ) {
        RotatingMandala(Modifier.size(120.dp).align(Alignment.CenterEnd).offset(x = 30.dp), alpha = 0.08f)
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(kicker.uppercase(), color = GoldSoft, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Row(verticalAlignment = Alignment.Bottom) {
                        AnimatedCount(value, MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold), Color.White)
                        Text(" $unit", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 3.dp))
                    }
                }
                if (action != null) GoldPill(action, actionIcon, onClick = onAction)
            }
            if (figures.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                figures.forEach { f ->
                    Surface(Modifier.weight(1f), shape = RoundedCornerShape(12.dp), color = Color.White.copy(alpha = 0.10f), border = BorderStroke(0.6.dp, Gold.copy(alpha = 0.25f))) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            if (f.text != null) Text(f.text, color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                            else AnimatedCount(f.value, MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), Color.White)
                            Text(" ${f.label}", color = Gold, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, maxLines = 1)
                        }
                    }
                }
            }
            if (note != null) Text(note, color = Color(0xFFFFC46B), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Gold gradient pill with a slow shine: the main action of a screen. */
@Composable
internal fun GoldPill(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val alpha by animateFloatAsState(if (enabled) 1f else 0.45f, label = "goldAlpha")
    Box(
        modifier.graphicsLayer { this.alpha = alpha }
            .shadow(if (enabled) 8.dp else 0.dp, RoundedCornerShape(50), ambientColor = Gold, spotColor = Gold).clip(RoundedCornerShape(50))
            .background(RoyalGold).shine(periodMs = 2600, alpha = 0.35f)
            .bouncyClick(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Icon(icon, contentDescription = null, tint = NavyDeep, modifier = Modifier.size(18.dp))
            Text((if (icon != null) " " else "") + text, color = NavyDeep, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** 44dp search pill across the row, glowing gold while focused, with an × to clear and an optional trailing slot. */
@Composable
internal fun RoyalSearchPill(
    query: String, hint: String, onChange: (String) -> Unit,
    onFocus: (Boolean) -> Unit = {}, trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val border by animateColorAsState(if (focused) Gold else GoldSoft, tween(220), label = "pillBorder")
    val lift by animateDpAsState(if (focused) 5.dp else 1.dp, label = "pillLift")
    Surface(shape = RoundedCornerShape(50), color = Color.White, border = BorderStroke(if (focused) 1.5.dp else 1.dp, border), shadowElevation = lift, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = if (focused) Saffron2 else Navy, modifier = Modifier.size(20.dp))
            Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text(hint, color = Muted2, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                BasicTextField(
                    query, onChange, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Navy),
                    cursorBrush = SolidColor(Saffron2),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
                )
            }
            AnimatedVisibility(query.isNotEmpty(), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                Box(Modifier.size(32.dp).clip(CircleShape).bouncyClick { onChange("") }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(Muted2.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = Navy, modifier = Modifier.size(14.dp))
                    }
                }
            }
            trailing?.invoke(this)
        }
    }
}

private val Saffron2 = com.iskcon.bbt.ui.theme.Saffron

/** Full-width segmented switch with a navy pill that glides to the chosen option. */
@Composable
internal fun RoyalSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, dark: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(50), color = if (dark) Color.White.copy(alpha = 0.10f) else Color.White,
        border = BorderStroke(0.8.dp, Gold.copy(alpha = if (dark) 0.35f else 0.5f)), modifier = modifier.fillMaxWidth()
    ) {
        BoxWithConstraints(Modifier.padding(3.dp).fillMaxWidth().height(34.dp)) {
            val slot = maxWidth / options.size.coerceAtLeast(1)
            val x by animateDpAsState(slot * selected, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow), label = "segX")
            Box(
                Modifier.offset(x = x).width(slot).fillMaxHeight().clip(RoundedCornerShape(50))
                    .background(if (dark) RoyalGold else Brush.horizontalGradient(listOf(NavyDeep, Navy)))
            )
            Row(Modifier.fillMaxSize()) {
                options.forEachIndexed { i, label ->
                    val on = i == selected
                    val fg by animateColorAsState(
                        when { dark && on -> NavyDeep; dark -> Color.White; on -> GoldSoft; else -> Navy }, tween(240), label = "segFg"
                    )
                    Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50)).bouncyClick { onSelect(i) }, contentAlignment = Alignment.Center) {
                        Text(label, color = fg, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** White panel with a serif title, a short gold rule and optional icon / trailing action. */
@Composable
internal fun RoyalPanel(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    action: (@Composable () -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit
) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = Color.White, shadowElevation = 2.dp, border = BorderStroke(0.5.dp, GoldSoft)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(GoldSoft.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = Navy, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Text(title, color = Navy, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                action?.invoke()
            }
            Box(Modifier.padding(top = 6.dp, bottom = 10.dp).width(36.dp).height(2.dp).clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Gold, Color(0xFFE09A1F)))))
            body()
        }
    }
}

/** Chip that shows a gold tick when on (replaces plain filter chips in forms). */
@Composable
internal fun RoyalToggle(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) Navy else Color.White, tween(220), label = "togBg")
    val fg by animateColorAsState(if (selected) GoldSoft else Navy, tween(220), label = "togFg")
    val tick by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.5f), label = "tick")
    Surface(
        Modifier.bouncyClick(onClick = onClick), shape = RoundedCornerShape(50), color = bg,
        border = BorderStroke(if (selected) 1.dp else 0.8.dp, if (selected) Gold else Gold.copy(alpha = 0.5f)),
        shadowElevation = if (selected) 3.dp else 0.dp
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tick > 0.01f) {
                Box(Modifier.size(16.dp * tick).clip(CircleShape).background(RoyalGold), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = NavyDeep, modifier = Modifier.size(11.dp * tick))
                }
                Spacer(Modifier.width(6.dp * tick))
            }
            Text(text, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** A labelled switch row inside a panel. */
@Composable
internal fun RoyalSwitchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Navy, fontWeight = FontWeight.SemiBold)
            if (sub != null) Text(sub, color = Muted2, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Success))
    }
}

/** Back arrow in a soft disc, a serif title and an optional trailing slot: the top line of inner More screens. */
@Composable
internal fun MoreBackRow(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(Navy.copy(alpha = 0.08f)).bouncyClick(onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Navy, modifier = Modifier.size(20.dp))
        }
        Text(title, color = Navy, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Serif, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing?.invoke()
    }
}

/** Bar that rises from the bottom when [visible]: Undo / Cancel on the left, a gold save pill on the right. */
@Composable
internal fun ColumnScope.RoyalSaveBar(visible: Boolean, label: String, enabled: Boolean, onSave: () -> Unit, cancelLabel: String = "Undo", onCancel: () -> Unit) {
    AnimatedVisibility(visible, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        Surface(color = Color.White, shadowElevation = 12.dp, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onCancel) { Text(cancelLabel, color = Muted2) }
                Spacer(Modifier.weight(1f))
                GoldPill(label, Icons.Filled.Check, enabled = enabled, onClick = onSave)
            }
        }
    }
}

/**
 * Premium dialog: navy header with a slowly turning mandala, a small caps kicker and a serif title,
 * an ivory body, and Cancel + a gold confirm pill. Springs in.
 */
@Composable
internal fun RoyalDialog(
    kicker: String,
    title: String,
    onDismiss: () -> Unit,
    confirm: String? = null,
    confirmEnabled: Boolean = true,
    onConfirm: () -> Unit = {},
    dismiss: String = "Cancel",
    headerExtra: (@Composable () -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit
) {
    val pop = remember { Animatable(0.88f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp), color = Ivory, border = BorderStroke(1.dp, Gold.copy(alpha = 0.6f)), shadowElevation = 18.dp,
            modifier = Modifier.fillMaxWidth().graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = ((pop.value - 0.88f) / 0.12f).coerceIn(0f, 1f) }
        ) {
            Column {
                Box(Modifier.fillMaxWidth().background(RoyalNavy)) {
                    // In a box of its own, so the drawing does not make the header taller than its text.
                    Box(Modifier.matchParentSize()) { RotatingMandala(Modifier.align(Alignment.TopEnd).offset(x = 60.dp, y = (-10).dp).requiredSize(170.dp), alpha = 0.12f) }
                    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        headerExtra?.let { it(); Spacer(Modifier.width(14.dp)) }
                        Column {
                            Text(kicker.uppercase(), color = GoldSoft, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                            Text(title, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(2.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Gold, Color.Transparent))))
                // Only the middle scrolls: the buttons below stay in sight however long it is.
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { body() }
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text(dismiss, color = Muted2) }
                    Spacer(Modifier.weight(1f))
                    if (confirm != null) GoldPill(confirm, Icons.Filled.Check, enabled = confirmEnabled, onClick = onConfirm)
                }
            }
        }
    }
}

/** Avatar with a gold ring: the person's photo, or initials on a navy disc. */
@Composable
internal fun RingAvatar(name: String, size: androidx.compose.ui.unit.Dp, photo: androidx.compose.ui.graphics.ImageBitmap? = null) {
    Box(Modifier.size(size).clip(CircleShape).background(RoyalGold).padding(2.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(Brush.linearGradient(listOf(Navy, NavyDeep))), contentAlignment = Alignment.Center) {
            if (photo != null) {
                androidx.compose.foundation.Image(photo, contentDescription = "Photo of $name", contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                return@Box
            }
            val initials = name.trim().split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "?" }
            Text(initials, color = GoldSoft, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.36f).sp, textAlign = TextAlign.Center)
        }
    }
}

/** Light gold border box used around small icon actions on cards. */
@Composable
internal fun IconPill(icon: ImageVector, text: String, color: Color = Navy, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50), color = color.copy(alpha = 0.07f), border = BorderStroke(0.8.dp, color.copy(alpha = 0.3f)),
        modifier = Modifier.graphicsLayer { alpha = if (enabled) 1f else 0.45f }.bouncyClick(enabled = enabled, onClick = onClick)
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
            Text(" $text", color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}
