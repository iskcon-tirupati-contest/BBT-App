package com.iskcon.bbt.ui.screens.live

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.Navy
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.Instant

/**
 * Offline selling (Phase 12).
 *
 * When the network is down, a cash or stall-QR sale is saved on the phone (the "outbox") with the time it was rung,
 * the stall stock shown on screen goes down, and selling continues. Every 15 s (and on "Sync now") the outbox is sent
 * in order. Each sale keeps its requestId, so a sale that did reach the server before the network dropped is never
 * recorded twice. A sale the server refuses (shift closed, stock gone) stays in the list marked "could not sync" for
 * the stall manager. Razorpay UPI always needs the network.
 */
object OfflineStore {
    private const val OUTBOX = "outbox"
    private const val CACHE = "cache"

    fun load(prefs: SharedPreferences, session: LiveSession) {
        session.outbox.clear()
        val a = runCatching { JSONArray(prefs.getString(OUTBOX, "[]")) }.getOrDefault(JSONArray())
        for (i in 0 until a.length()) session.outbox.add(a.getJSONObject(i))
    }

    fun save(prefs: SharedPreferences, session: LiveSession): Boolean =
        prefs.edit().putString(OUTBOX, JSONArray(session.outbox.map { it }).toString()).commit()

    /** Queue a sale body that failed for lack of network. Returns a stand-in response for the success dialog. */
    fun enqueueSale(prefs: SharedPreferences, session: LiveSession, payload: JSONObject): JSONObject {
        if (!payload.has("clientCreatedAt")) payload.put("clientCreatedAt", Instant.now().toString())
        val item = JSONObject().put("path", "/sales").put("actor", session.actorId).put("payload", payload).put("at", payload.getString("clientCreatedAt"))
        session.outbox.add(item)
        if (!save(prefs, session)) { session.outbox.remove(item); throw IllegalStateException("Could not save the sale on this phone") }
        // Keep on-screen stock honest until the next refresh.
        val sold = mutableMapOf<String, Int>()
        for (key in listOf("lines", "offers")) {
            val lines = payload.optJSONArray(key) ?: continue
            for (i in 0 until lines.length()) lines.getJSONObject(i).let { sold.merge(it.optString("bookId"), it.optInt("quantity")) { a, b -> a + b } }
        }
        val loc = payload.optString("locationId")
        session.stock = session.stock.map { row ->
            val q = sold[row.optString("book_id")]
            if (q != null && row.optString("location_id") == loc) JSONObject(row.toString()).put("quantity", row.optInt("quantity") - q) else row
        }
        session.offline = true
        return JSONObject().put("id", payload.optString("requestId")).put("offline", true).put("totalPaise", session.cartEstimatePaise).put("donationPaise", session.donationPaise)
    }

    /** Sends queued sales in order. Returns how many were recorded. Stops at the first network failure. */
    suspend fun sync(prefs: SharedPreferences, session: LiveSession): Int {
        var done = 0
        for (item in session.outbox.toList()) {
            if (item.optString("actor") != session.actorId || item.has("error")) continue
            try {
                request(item.getString("path"), session.token, item.getJSONObject("payload"))
                session.outbox.remove(item); done++
            } catch (e: ApiError) {
                when {
                    e.status == 401 -> break
                    // Same requestId already recorded (it reached the server before the network dropped).
                    e.status == 409 && e.body.contains("Request ID reused") -> { session.outbox.remove(item); done++ }
                    else -> {
                        val i = session.outbox.indexOf(item)
                        if (i >= 0) session.outbox[i] = JSONObject(item.toString()).put("error", e.message ?: "Rejected")
                    }
                }
            } catch (_: IOException) {
                session.offline = true
                break
            }
            save(prefs, session)
        }
        save(prefs, session)
        if (done > 0) session.offline = false
        return done
    }

    fun remove(prefs: SharedPreferences, session: LiveSession, item: JSONObject) {
        session.outbox.remove(item)
        save(prefs, session)
    }

    /** Last good copy of what a seller needs to keep selling after an app restart without network. */
    fun saveCache(prefs: SharedPreferences, session: LiveSession) {
        val c = JSONObject()
            .put("locations", JSONArray(session.locations))
            .put("stock", JSONArray(session.stock.filter { s -> session.stallLocations.any { it.optString("id") == s.optString("location_id") } }))
            .put("shifts", JSONArray(session.shifts))
            .put("qrs", JSONArray(session.qrs))
            .put("stallId", session.stallId)
            .put("savedAt", Instant.now().toString())
        prefs.edit().putString(CACHE, c.toString()).apply()
    }

    fun loadCache(prefs: SharedPreferences, session: LiveSession): Boolean {
        val c = runCatching { JSONObject(prefs.getString(CACHE, "") ?: "") }.getOrNull() ?: return false
        fun list(k: String) = c.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()
        session.locations = list("locations")
        session.stock = list("stock")
        session.shifts = list("shifts")
        session.qrs = list("qrs")
        session.stallId = c.optString("stallId")
        session.offline = true
        return session.locations.isNotEmpty()
    }

    fun isNetwork(e: Throwable) = e is IOException
}

/** Banner on seller screens: offline status, sales waiting to sync, and sales the server refused. */
@Composable
fun OutboxBanner(session: LiveSession, onSync: () -> Unit, onRemove: (JSONObject) -> Unit) {
    val mine = session.outbox.filter { it.optString("actor") == session.actorId }
    val waiting = mine.filter { !it.has("error") }
    val failed = mine.filter { it.has("error") }
    val others = session.outbox.size - mine.size
    if (!session.offline && session.outbox.isEmpty()) return
    var confirm by remember { mutableStateOf<JSONObject?>(null) }
    Surface(color = Gold.copy(alpha = 0.18f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(if (session.offline) Icons.Filled.CloudOff else Icons.Filled.CloudUpload, contentDescription = null, tint = Navy, modifier = Modifier.size(20.dp))
                Text(
                    when {
                        waiting.isNotEmpty() -> "${waiting.size} ${if (waiting.size == 1) "sale" else "sales"} saved on this phone, waiting to sync"
                        session.offline -> "No network: selling offline (cash / stall QR)"
                        else -> "Sales to check"
                    },
                    color = Navy, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)
                )
                if (waiting.isNotEmpty() || session.offline) OutlinedButton(enabled = !session.busy, onClick = onSync) { Text("Sync now") }
            }
            if (waiting.isNotEmpty()) Text("Sync before the shift is closed. Don't log out until it's done.", style = MaterialTheme.typography.bodySmall)
            failed.forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Not recorded (${f.optString("at").take(16).replace('T', ' ')}): ${f.optString("error")}", color = Danger,
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { confirm = f }) { Text("Remove") }
                }
            }
            if (others > 0) Text("$others offline ${if (others == 1) "sale" else "sales"} from another login: that person must log in on this phone to sync.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
    confirm?.let { f ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Remove this sale?") },
            text = { Text("The server refused it, so it is not counted anywhere. Tell the stall manager (money taken, books given) before removing it.") },
            confirmButton = { OutlinedButton(onClick = { onRemove(f); confirm = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Keep") } }
        )
    }
}
