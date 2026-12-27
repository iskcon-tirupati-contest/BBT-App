package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.BbtAdminTheme
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import kotlinx.coroutines.delay
import org.json.JSONObject

/** Home for the BBT admin: buying books from suppliers (the super admin approves the orders). */
@Composable
fun PurchaseShell(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    pending: PendingActions,
    onLogout: () -> Unit
) = BbtAdminTheme {
    LaunchedEffect(session.message) {
        if (session.message.isNotEmpty()) { delay(5000); session.message = "" }
    }
    Column(Modifier.fillMaxSize().background(Ivory).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Box(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(NavyDeep, Navy, NavyDeep)))) {
            RotatingMandala(Modifier.size(120.dp).align(Alignment.CenterEnd).offset(x = 40.dp), alpha = 0.10f)
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(salutation(session.displayName.ifBlank { session.username }), color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text("BBT admin • buying books", color = GoldSoft, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                    LotusEmblem(Modifier.size(24.dp))
                    IconButton(enabled = !session.busy, onClick = { session.message = ""; session.showMyProfile = true }) {
                        Icon(Icons.Filled.Person, contentDescription = "My profile", tint = GoldSoft)
                    }
                    IconButton(enabled = !session.busy, onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Logout", tint = GoldSoft)
                    }
                }
                Box(Modifier.fillMaxWidth().height(2.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Gold, Color.Transparent))))
            }
        }
        PendingBanner(session, pending)
        if (session.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold, trackColor = GoldSoft.copy(alpha = 0.4f))
        Box(Modifier.weight(1f)) { PurchasingWorkspace(session, run, submit) }
        AnimatedVisibility(session.message.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), shape = RoundedCornerShape(14.dp), color = NavyDeep, shadowElevation = 6.dp) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Gold))
                    Text(session.message, color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp))
                }
            }
        }
    }
}
