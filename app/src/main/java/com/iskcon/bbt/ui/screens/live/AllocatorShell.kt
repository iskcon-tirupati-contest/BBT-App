package com.iskcon.bbt.ui.screens.live

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.BbtAdminTheme
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.delay
import org.json.JSONObject

/** Home for the stall manager: who works at which stall, and the list of staff. Nothing else. */
@Composable
fun AllocatorShell(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    pending: PendingActions,
    onLogout: () -> Unit
) = BbtAdminTheme {
    var people by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(session.message) { if (session.message.isNotEmpty()) { delay(5000); session.message = "" } }
    BackHandler(enabled = people) { people = false }
    Column(Modifier.fillMaxSize().background(Ivory).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Column(Modifier.fillMaxWidth().background(NavyDeep)) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(session.displayName.ifBlank { session.username }, color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text("Stall manager", color = GoldSoft, style = MaterialTheme.typography.bodySmall)
                }
                NotificationBell(session)
                IconButton(enabled = !session.busy, onClick = { session.message = ""; session.showMyProfile = true }) { Icon(Icons.Filled.Person, contentDescription = "My profile", tint = GoldSoft) }
                IconButton(enabled = !session.busy, onClick = onLogout) { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Logout", tint = GoldSoft) }
            }
            RoyalSegmented(listOf("Allocate stalls", "Staff list"), if (people) 1 else 0, { people = it == 1 }, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), dark = true)
        }
        PendingBanner(session, pending)
        if (session.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold, trackColor = GoldSoft.copy(alpha = 0.4f))
        Box(Modifier.weight(1f)) {
            if (people) StaffPhoneList(session)
            else AdminShiftsTab(session = session, run = run, submit = submit, refreshAll = refreshAll)
        }
        if (session.message.isNotEmpty()) Surface(Modifier.fillMaxWidth(), color = NavyDeep) {
            Text(session.message, color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun StaffPhoneList(session: LiveSession) {
    val context = LocalContext.current
    var q by rememberSaveable { mutableStateOf("") }
    val shown = session.staff.filter { w -> q.isBlank() || listOf("full_name", "display_name", "username", "mobile", "employee_code").any { w.optString(it).contains(q.trim(), ignoreCase = true) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { CompactSearch(q) { q = it } }
        item { Muted("${shown.size} people") }
        if (shown.isEmpty()) item { RoyalEmpty(Icons.Filled.Groups, "Nobody found") }
        items(shown, key = { it.optString("id") }) { w ->
            val mobile = w.clean("mobile")
            RoyalCard(padding = 12) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(staffLabel(w), 42.dp)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(staffLabel(w), color = Navy, fontWeight = FontWeight.Bold)
                        Muted(listOf(roleLabel(w.optString("role")), mobile.ifBlank { "no mobile number" }).joinToString(" • "))
                        val stalls = w.optJSONArray("location_names").toStringList()
                        if (stalls.isNotEmpty()) Muted(stalls.joinToString(", "))
                    }
                    if (mobile.isNotBlank()) IconButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$mobile"))) } }) {
                        Icon(Icons.Filled.Call, contentDescription = "Call", tint = Success)
                    }
                }
            }
        }
    }
}
