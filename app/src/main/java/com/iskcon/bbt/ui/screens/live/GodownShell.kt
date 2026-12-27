package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Home for the godown keeper: receive supply, dispatch challans, receive returns, count stock. */
@Composable
fun GodownShell(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    pending: PendingActions,
    onLogout: () -> Unit
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        BrandBar(
            title = session.locations.filter { it.optString("kind") == "godown" }.joinToString { it.optString("name") }.ifBlank { "Godown" },
            subtitle = "Godown keeper • " + session.displayName.ifBlank { session.username }
        ) {
            Row {
                NotificationBell(session)
                TextButton(enabled = !session.busy, onClick = { session.message = ""; session.showMyProfile = true }) { Text("Profile", color = Color.White) }
                TextButton(enabled = !session.busy, onClick = onLogout) { Text("Logout", color = Color.White) }
            }
        }
        PendingBanner(session, pending)
        if (session.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (session.message.isNotEmpty()) {
            Text(session.message, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
        }
        Box(Modifier.weight(1f)) { InventoryWorkspace(session, run, submit, refreshAll) }
    }
}
