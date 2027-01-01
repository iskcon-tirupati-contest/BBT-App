package com.iskcon.bbt.ui.screens.live

import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Gold
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.Close
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Ink
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/**
 * Text field that accepts a hardware barcode scanner (types the code, then Enter) or typing, plus a camera button
 * (Google code scanner). onSubmit receives the raw text on Enter/search or the camera result.
 */
@Composable
fun ScanInput(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    label: String,
    onCameraError: (String) -> Unit,
    modifier: Modifier = Modifier,
    onCamera: (() -> Unit)? = null,
    /** Keep focus for hardware wedge scanners, but do not pop the soft keyboard over the catalogue. */
    autofocus: Boolean = true,
    /** Writes this word on an orange camera button. */
    scanLabel: String? = null
) {
    val focus = remember { FocusRequester() }
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    fun openCamera() {
        keyboard?.hide()
        focusManager.clearFocus(force = true)
        if (onCamera != null) onCamera()
        else GmsBarcodeScanning.getClient(context).startScan()
            .addOnSuccessListener { b -> b.rawValue?.let(onSubmit) }
            .addOnFailureListener { onCameraError("Camera scan unavailable: ${it.message}") }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = { v -> if (v.contains('\n')) onSubmit(v.replace("\n", "")) else onValueChange(v) },
            placeholder = { Text(label) },
            leadingIcon = if (scanLabel != null) null else ({ Icon(Icons.Filled.Search, contentDescription = null, tint = Navy) }),
            trailingIcon = if (scanLabel != null && value.isNotEmpty()) ({ IconButton(onClick = { onValueChange("") }) { Icon(Icons.Filled.Close, contentDescription = "Clear", tint = Navy) } }) else null,
            singleLine = true,
            shape = RoundedCornerShape(if (scanLabel != null) 10.dp else 28.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                focusedBorderColor = Gold, unfocusedBorderColor = GoldSoft
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); onSubmit(value) }),
            modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent { e ->
                if (e.key == Key.Enter || e.key == Key.NumPadEnter) {
                    if (e.type == KeyEventType.KeyUp) onSubmit(value)
                    true
                } else false
            }
        )
        if (scanLabel != null) Surface(onClick = { openCamera() }, shape = RoundedCornerShape(10.dp), color = Saffron, modifier = Modifier.height(50.dp)) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.QrCodeScanner, contentDescription = null, tint = Ink, modifier = Modifier.size(22.dp))
                Text(scanLabel, color = Ink, fontWeight = FontWeight.Bold)
            }
        } else Surface(
            onClick = { openCamera() },
            shape = RoundedCornerShape(14.dp), color = Color.White, border = BorderStroke(1.dp, GoldSoft), shadowElevation = 2.dp,
            modifier = Modifier.size(54.dp)
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan with camera", tint = Navy, modifier = Modifier.size(28.dp)) }
        }
    }
    // A USB or Bluetooth scanner counts as a keyboard and needs the cursor here. Without one the cursor stays away:
    // coming back to the app would open the phone's keyboard over the books.
    val scanner = androidx.compose.ui.platform.LocalConfiguration.current.keyboard != android.content.res.Configuration.KEYBOARD_NOKEYS
    androidx.lifecycle.compose.LifecycleResumeEffect(autofocus, scanner) {
        if (autofocus && scanner) { runCatching { focus.requestFocus() }; keyboard?.hide() }
        onPauseOrDispose { if (focused && value.isEmpty()) focusManager.clearFocus() }
    }
}

/** Splits pasted spreadsheet text (tab- or comma-separated) into rows, dropping blank lines and a header row. */
fun parsePasted(text: String, headerFirstCell: String): List<List<String>> =
    text.lines().map { it.trimEnd('\r') }.filter { it.isNotBlank() }
        .map { line -> (if ('\t' in line) line.split('\t') else line.split(',')).map { it.trim() } }
        .filterIndexed { i, cells -> !(i == 0 && cells.firstOrNull().equals(headerFirstCell, ignoreCase = true)) }

private fun JSONArray?.list(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

/**
 * Godown keeper / admin: get the catalogue scannable. Pick a title (or scan first), scan its barcode, link.
 * Admin can also paste "SKU, barcode" rows from a spreadsheet.
 */
@Composable
fun BarcodesSection(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var coverage by remember { mutableStateOf<JSONObject?>(null) }
    var scan by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<JSONObject?>(null) } // title waiting for its barcode
    var pendingCode by remember { mutableStateOf<String?>(null) } // scanned code waiting for a title
    var bookSearch by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var paste by remember { mutableStateOf("") }
    var importResult by remember { mutableStateOf<JSONObject?>(null) }
    var linkedHit by remember { mutableStateOf<JSONObject?>(null) } // scanned code that is already linked

    var recent by remember { mutableStateOf(emptyList<JSONObject>()) }
    var showRecent by remember { mutableStateOf(false) }

    suspend fun loadCoverage() {
        coverage = JSONObject(request("/barcodes/coverage", session.token))
        recent = rows(request("/barcodes/recent", session.token))
    }
    LaunchedEffect(BarcodeBridge.rounds) { while (session.busy) delay(100); run { loadCoverage() } }

    suspend fun linkNow(bookId: String, title: String, code: String) {
        submit("/barcodes", JSONObject().put("requestId", newRequestId()).put("bookId", bookId).put("code", code))
        note = true to "Linked $code → $title"
        target = null; pendingCode = null; bookSearch = ""
        loadCoverage()
    }
    fun link(bookId: String, title: String, code: String) = run { linkNow(bookId, title, code) }

    fun onScan(raw: String) {
        val code = raw.uppercase().filter { it.isLetterOrDigit() }
        scan = ""
        linkedHit = null
        if (code.length < 4) { note = false to "Too short for a barcode"; return }
        run {
            val existing = runCatching { JSONObject(request("/barcodes/$code", session.token)) }
                .recoverCatching { if (it is ApiError && it.status == 404) null else throw it }.getOrThrow()
            val t = target
            when {
                existing != null -> {
                    note = false to "$code is already ${existing.optString("title")} (${existing.optString("language")})"
                    linkedHit = existing
                }
                t != null -> linkNow(t.optString("book_id"), t.optString("title"), code)
                else -> { pendingCode = code; note = true to "New barcode $code: pick its title below" }
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        coverage?.let { c ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("${c.optInt("stocked_with_code")} of ${c.optInt("stocked")} stocked titles can be scanned", style = MaterialTheme.typography.titleMedium)
                    Muted("${c.optInt("with_code")} of ${c.optInt("books")} catalogue titles have a barcode.")
                }
            }
        }

        SectionTitle("Scan round")
        Muted("The quick way: choose a place, scan a book, tap its title, scan the next one. The camera stays open.")
        val places = session.stock.filter { it.optInt("quantity") > 0 && hasNoBarcode(it) }.groupBy { it.optString("location_id") }
            .mapNotNull { (id, list) -> session.workLocations.firstOrNull { it.optString("id") == id }?.let { it to list.size } }
            .sortedWith(compareByDescending<Pair<JSONObject, Int>> { it.first.optString("kind") == "stall" }.thenByDescending { it.second })
        if (places.isEmpty()) Muted("Every book in stock already has a barcode.")
        places.forEach { (p, n) ->
            Card(Modifier.fillMaxWidth().clickable { BarcodeBridge.round = p }) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.optString("name"), fontWeight = FontWeight.Medium)
                        Muted("$n titles without a barcode")
                    }
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = "Start", tint = Navy)
                }
            }
        }

        if (recent.isNotEmpty()) {
            SectionTitle("Linked lately")
            Muted("Who gave which book its barcode. Undo a wrong one.")
            (if (showRecent) recent else recent.take(5)).forEach { r ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${r.optString("title")} (${r.optString("language")})", fontWeight = FontWeight.Medium)
                        Muted("${r.optString("code")} • ${r.optString("by_name")}${if (r.optString("by_role") == "seller") " while selling" else ""}")
                    }
                    TextButton(enabled = !session.busy, onClick = { run { unlinkBarcode(session, r.optString("code")); note = true to "Undone: ${r.optString("title")}"; loadCoverage() } }) { Text("Undo", color = Danger) }
                }
            }
            if (recent.size > 5) TextButton(onClick = { showRecent = !showRecent }) { Text(if (showRecent) "Show fewer" else "Show all ${recent.size}") }
        }

        SectionTitle("Scan and link")
        target?.let { Text("Next scan links to: ${it.optString("title")} (${it.optString("language")})", fontWeight = FontWeight.Medium) }
        ScanInput(scan, { scan = it }, { onScan(it) }, "Scan a book's barcode", onCameraError = { note = false to it }, modifier = Modifier.fillMaxWidth())
        note?.let { (good, text) -> Text(text, color = if (good) Success else Danger) }
        linkedHit?.let { hit ->
            TextButton(enabled = !session.busy && session.pending.isEmpty(), onClick = {
                run {
                    submit("/barcodes/unlink", JSONObject().put("requestId", newRequestId()).put("code", hit.optString("code")))
                    note = true to "Unlinked ${hit.optString("code")} from ${hit.optString("title")}"
                    linkedHit = null
                    loadCoverage()
                }
            }) { Text("Wrong book? Unlink this barcode") }
        }
        if (target != null || pendingCode != null) TextButton(onClick = { target = null; pendingCode = null }) { Text("Clear selection") }

        pendingCode?.let { code ->
            OutlinedTextField(bookSearch, { bookSearch = it }, label = { Text("Find the title for $code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (bookSearch.length >= 2) {
                session.books.filter { b ->
                    b.optBoolean("active", true) && listOf("title", "sku", "language").any { b.optString(it).contains(bookSearch, ignoreCase = true) }
                }.take(30).forEach { b ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(b.optString("title"))
                            Muted("${b.optString("language")} • ${b.optString("sku")}")
                        }
                        FilledTonalButton(enabled = !session.busy, onClick = { link(b.optString("id"), b.optString("title"), code) }) { Text("Link") }
                    }
                }
            }
        }

        val missing = coverage?.optJSONArray("missing").list()
        SectionTitle("Stocked titles without a barcode (${missing.size})")
        Muted("Tap a title, then scan the barcode printed on that book.")
        missing.take(100).forEach { m ->
            val selected = target?.optString("book_id") == m.optString("book_id")
            Card(
                Modifier.fillMaxWidth().clickable { target = m; pendingCode = null },
                colors = if (selected) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else CardDefaults.cardColors()
            ) {
                Column(Modifier.padding(10.dp)) {
                    Text(m.optString("title"), fontWeight = FontWeight.Medium)
                    Muted("${m.optString("language")} • ${m.optString("sku")} • ${m.optInt("units")} units in stock")
                }
            }
        }

        if (session.isSuperAdmin) {
            SectionTitle("Bulk import (admin)")
            Muted("Paste two columns from a spreadsheet: SKU, barcode. One book per line.")
            OutlinedTextField(paste, { paste = it }, label = { Text("SKU, barcode") }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp))
            val rows = parsePasted(paste, "sku").filter { it.size >= 2 }
            Button(enabled = rows.isNotEmpty() && !session.busy && session.pending.isEmpty(), onClick = {
                val arr = JSONArray().also { a -> rows.forEach { a.put(JSONObject().put("sku", it[0]).put("code", it[1])) } }
                run {
                    importResult = submit("/barcodes/import", JSONObject().put("requestId", newRequestId()).put("rows", arr))
                    paste = ""
                    loadCoverage()
                    refreshAll()
                }
            }) { Text("Import ${rows.size} rows") }
            importResult?.let { r ->
                Text("Linked ${r.optInt("linked")} • already linked ${r.optInt("already")} • skipped ${r.optJSONArray("skipped")?.length() ?: 0}")
                r.optJSONArray("skipped").list().take(50).forEach { s ->
                    Muted("Line ${s.optInt("line")}: ${s.optString("sku")} ${s.optString("code")} → ${s.optString("reason")}")
                }
            }
        }
    }
}

/** Admin: create many staff by pasting rows from a spreadsheet. Nothing is created unless every row is valid. */
@Composable
fun StaffBulkImport(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var open by remember { mutableStateOf(false) }
    var paste by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<JSONObject?>(null) }
    Text("Bulk add staff", style = MaterialTheme.typography.titleMedium)
    if (!open) {
        TextButton(onClick = { open = true }) { Text("Paste from spreadsheet") }
        return
    }
    Muted("Columns: username, password (8+), role (seller / stall_manager / godown_manager / auditor), display name, employee code, locations (separate several with ;). Location names must match exactly.")
    OutlinedTextField(paste, { paste = it; result = null }, label = { Text("One person per line") }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp))
    val rows = parsePasted(paste, "username")
    Button(enabled = rows.isNotEmpty() && !session.busy && session.pending.isEmpty(), onClick = {
        val arr = JSONArray().also { a ->
            rows.forEach { c ->
                a.put(
                    JSONObject().put("username", c.getOrElse(0) { "" }).put("password", c.getOrElse(1) { "" })
                        .put("role", c.getOrElse(2) { "" }).put("displayName", c.getOrElse(3) { "" })
                        .put("employeeCode", c.getOrElse(4) { "" }).put("locations", c.getOrElse(5) { "" })
                )
            }
        }
        run {
            val r = submit("/staff/import", JSONObject().put("requestId", newRequestId()).put("rows", arr))
            result = r
            if (r.optBoolean("ok")) { paste = ""; refreshAll() }
        }
    }) { Text("Check and create ${rows.size}") }
    result?.let { r ->
        if (r.optBoolean("ok")) {
            Text("Created ${r.optJSONArray("created")?.length() ?: 0} staff. Share each password privately.", color = Success)
        } else {
            Text("Nothing created. Fix these rows and try again:", color = Danger)
            r.optJSONArray("errors").list().forEach { e ->
                Muted("Line ${e.optInt("line")} ${e.optString("username")}: ${e.optString("reason")}")
            }
        }
    }
    TextButton(onClick = { open = false; paste = ""; result = null }) { Text("Close") }
}
