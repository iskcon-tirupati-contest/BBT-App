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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.Instant

/**
 * Sales kept on the phone until the server has them (the "outbox").
 *
 * Every cash and stall-QR sale is saved here first, so the next customer can be served at once. It is sent after a
 * short hold, during which the seller can still undo it. Without network it waits and is sent when the network is back.
 * Each sale keeps its requestId, so one that did reach the server before the network dropped is never recorded twice.
 * A sale the server refuses (shift closed, stock gone) stays in the list for the stall manager. Online payment always
 * needs the network.
 */
object OfflineStore {
    private const val OUTBOX = "outbox"
    private const val CACHE = "cache"
    const val HOLD_MS = 10_000L
    /** A server that is restarting answers 5xx: try again this often before giving the sale to the manager. */
    private const val MAX_TRIES = 20
    private val sending = Mutex()

    fun load(prefs: SharedPreferences, session: LiveSession) {
        session.outbox.clear()
        val a = runCatching { JSONArray(prefs.getString(OUTBOX, "[]")) }.getOrDefault(JSONArray())
        for (i in 0 until a.length()) session.outbox.add(a.getJSONObject(i))
    }

    fun save(prefs: SharedPreferences, session: LiveSession): Boolean =
        prefs.edit().putString(OUTBOX, JSONArray(session.outbox.map { it }).toString()).commit()

    private fun idOf(item: JSONObject) = item.optJSONObject("payload")?.optString("requestId").orEmpty()
    private fun find(session: LiveSession, id: String) = session.outbox.indexOfFirst { idOf(it) == id }

    /** This person's sales that the server still has to get. */
    fun unsent(session: LiveSession) = session.outbox.filter { it.optString("actor") == session.actorId && !it.has("error") }

    fun due(item: JSONObject): Boolean {
        val left = item.optLong("holdUntil") - System.currentTimeMillis()
        return left <= 0 || left > HOLD_MS // the phone's clock was moved back
    }

    /** Save a sale on the phone; it goes to the server after the hold. Throws when the phone cannot save it. */
    fun hold(prefs: SharedPreferences, session: LiveSession, payload: JSONObject) {
        payload.put("clientCreatedAt", Instant.ofEpochMilli(serverNow(session)).toString()) // server time: a wrong phone clock must not get the sale refused
        val item = JSONObject().put("path", "/sales").put("actor", session.actorId).put("payload", payload)
            .put("at", payload.getString("clientCreatedAt")).put("holdUntil", System.currentTimeMillis() + HOLD_MS)
        session.outbox.add(item)
        if (!save(prefs, session)) { session.outbox.remove(item); throw IllegalStateException("Could not save the sale on this phone") }
        session.stock = moved(session.stock, listOf(item), -1)
    }

    /** Undo works only while the sale has never left the phone. */
    fun canUndo(session: LiveSession, id: String): Boolean =
        id.isNotEmpty() && session.outbox.any { idOf(it) == id && it.has("holdUntil") && !it.optBoolean("sent") }

    fun undo(prefs: SharedPreferences, session: LiveSession, id: String): Boolean {
        if (!canUndo(session, id)) return false
        val item = session.outbox.removeAt(find(session, id))
        if (!save(prefs, session)) { session.outbox.add(item); return false }
        session.stock = moved(session.stock, listOf(item), 1)
        return true
    }

    /** Stock rows with the books of [sales] taken off (-1) or put back (1). */
    private fun moved(stock: List<JSONObject>, sales: List<JSONObject>, sign: Int): List<JSONObject> {
        val n = mutableMapOf<String, Int>()
        for (s in sales) {
            val payload = s.optJSONObject("payload") ?: continue
            for (key in listOf("lines", "offers")) {
                val lines = payload.optJSONArray(key) ?: continue
                for (i in 0 until lines.length()) lines.getJSONObject(i).let { n.merge(payload.optString("locationId") + it.optString("bookId"), it.optInt("quantity")) { a, b -> a + b } }
            }
        }
        if (n.isEmpty()) return stock
        return stock.map { row ->
            val q = n[row.optString("location_id") + row.optString("book_id")]
            if (q != null) JSONObject(row.toString()).put("quantity", maxOf(0, row.optInt("quantity") + sign * q)) else row
        }
    }

    /** The server's stock without the sales it has not got yet. */
    fun lessUnsent(session: LiveSession, stock: List<JSONObject>) = moved(stock, session.outbox.filter { !it.has("error") }, -1)

    /**
     * Sends the sales that are due ([all] = also those still in their hold), oldest first. Returns how many were
     * recorded. Stops at the first network failure.
     */
    suspend fun sync(prefs: SharedPreferences, session: LiveSession, all: Boolean = false): Int = sending.withLock {
        var done = 0
        fun change(id: String, edit: JSONObject.() -> Unit) {
            val i = find(session, id)
            if (i >= 0) session.outbox[i] = JSONObject(session.outbox[i].toString()).apply(edit)
        }
        for (id in unsent(session).filter { all || due(it) }.map { idOf(it) }) {
            val item = session.outbox.getOrNull(find(session, id)) ?: continue // undone meanwhile
            change(id) { put("sent", true) }
            save(prefs, session)
            try {
                val r = JSONObject(request(item.getString("path"), session.token, item.getJSONObject("payload")))
                session.outbox.removeAt(find(session, id)); done++
                session.saved?.let { if (it.requestId == id) session.saved = it.copy(saleId = r.optString("id")) }
            } catch (e: ApiError) {
                when {
                    e.status == 401 -> break
                    // Same requestId already recorded (it reached the server before the network dropped).
                    e.status == 409 && e.body.contains("Request ID reused") -> { session.outbox.removeAt(find(session, id)); done++ }
                    (e.status >= 500 || e.status == 429 || e.status == 408) && item.optInt("tries") < MAX_TRIES -> change(id) { put("tries", optInt("tries") + 1) }
                    else -> change(id) { put("error", e.message ?: "Rejected") }
                }
            } catch (_: IOException) {
                change(id) { put("tries", optInt("tries") + 1) }
                session.offline = true
                break
            }
            save(prefs, session)
        }
        save(prefs, session)
        if (done > 0) session.offline = false
        done
    }

    /** Give a refused sale another chance, after the manager has put right what was wrong. */
    fun retry(prefs: SharedPreferences, session: LiveSession, item: JSONObject) {
        val i = session.outbox.indexOf(item)
        if (i >= 0) session.outbox[i] = JSONObject(item.toString()).apply { remove("error"); remove("tries") }
        save(prefs, session)
    }

    fun remove(prefs: SharedPreferences, session: LiveSession, item: JSONObject) {
        session.outbox.remove(item)
        save(prefs, session)
    }

    /** Last good copy of what a seller needs to keep selling after an app restart without network. */
    fun saveCache(prefs: SharedPreferences, session: LiveSession) {
        val c = JSONObject()
            .put("locations", JSONArray(session.locations))
            // As the server sent it: the outbox is taken off again when this copy is read.
            .put("stock", JSONArray(moved(session.stock, session.outbox.filter { !it.has("error") }, 1).filter { s -> session.stallLocations.any { it.optString("id") == s.optString("location_id") } }))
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
        session.stock = lessUnsent(session, list("stock"))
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
internal fun OutboxBanner(session: LiveSession, onSync: () -> Unit, onRetry: (JSONObject) -> Unit, onRemove: (JSONObject) -> Unit) {
    val mine = session.outbox.filter { it.optString("actor") == session.actorId }
    // A sale on its normal way to the server is not worth a banner; one that could not be sent is.
    val waiting = mine.filter { !it.has("error") && (session.offline || it.optInt("tries") > 0 || !it.has("holdUntil")) }
    val failed = mine.filter { it.has("error") }
    val others = session.outbox.size - mine.size
    if (failed.isEmpty() && others == 0 && (session.selectedTab == LiveTab.Sell || !session.offline && waiting.isEmpty())) return // the Sell page says it in its header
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
                    TextButton(enabled = !session.busy, onClick = { onRetry(f) }) { Text("Try again") }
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
