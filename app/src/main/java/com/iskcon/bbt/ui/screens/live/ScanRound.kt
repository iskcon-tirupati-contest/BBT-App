package com.iskcon.bbt.ui.screens.live

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/*
 * Giving books their barcodes without hunting through a list. The book is scanned first; the app then offers only the
 * titles of that place that still have no barcode. Used by the scan round (admin, godown keeper) and while selling.
 */

/** Drawn over the whole app by LiveScreen, like the selling scanner. */
internal object BarcodeBridge {
    /** Place whose scan round is open. */
    var round by mutableStateOf<JSONObject?>(null)
    /** One title whose barcode is being scanned. */
    var one by mutableStateOf<JSONObject?>(null)
    /** Goes up with every barcode given or taken away: scan buttons draw again, the list itself does not. */
    var linked by mutableStateOf(0)
    /** Goes up when a round is closed, so lists can load again. */
    var rounds by mutableStateOf(0)
    /** Selling: the unknown barcode waiting for its book, and what to do with the answer. */
    var ask by mutableStateOf<Ask?>(null)
    class Ask(val code: String, val canAddSecond: Boolean, val onClose: () -> Unit, val onLinked: (JSONObject) -> Unit)
}

private fun codeOf(s: String) = s.uppercase().filter { it.isLetterOrDigit() }

internal fun hasNoBarcode(row: JSONObject): Boolean =
    (row.optJSONArray("barcodes")?.length() ?: 0) == 0 && row.optString("isbn").let { it.isBlank() || it == "null" }

/**
 * Links straight away, without the "pending transaction" store: a lost connection here must never hold up a sale, and
 * sending the same link twice is harmless.
 */
internal suspend fun linkBarcode(session: LiveSession, row: JSONObject, code: String, move: Boolean = false) {
    val body = JSONObject().put("requestId", newRequestId()).put("bookId", row.optString("book_id")).put("code", code)
    if (move) body.put("move", true)
    request("/barcodes", session.token, body)
    if (move) dropCode(session, code) // the title it was on is without it now
    // Every place that stocks the title can scan it from now on.
    session.stock.filter { it.optString("book_id") == row.optString("book_id") }.forEach { r ->
        r.put("barcodes", (r.optJSONArray("barcodes") ?: JSONArray()).put(code))
    }
    BarcodeBridge.linked++
}

private fun dropCode(session: LiveSession, code: String) = session.stock.forEach { r ->
    val a = r.optJSONArray("barcodes") ?: return@forEach
    r.put("barcodes", JSONArray().also { n -> (0 until a.length()).map { a.optString(it) }.filter { it != code }.forEach { n.put(it) } })
}

internal suspend fun unlinkBarcode(session: LiveSession, code: String) {
    request("/barcodes/unlink", session.token, JSONObject().put("requestId", newRequestId()).put("code", code))
    dropCode(session, code)
    BarcodeBridge.linked++
}

/** "Which book is this?": language buttons, search, and the titles still without a barcode. One tap links. */
@Composable
internal fun WhichBookPanel(
    code: String,
    note: String?,
    /** Titles without a barcode. */
    rows: List<JSONObject>,
    /** Also found by search: titles that already have another barcode (managers only). */
    others: List<JSONObject>,
    lang: String,
    onLang: (String) -> Unit,
    busy: Boolean,
    problem: String?,
    skipText: String,
    onSkip: () -> Unit,
    onPick: (JSONObject) -> Unit,
    modifier: Modifier = Modifier
) {
    var q by remember(code) { mutableStateOf("") }
    val languages = rows.map { it.optString("language") }.filter { it.isNotBlank() && it != "null" }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
    val chosen = if (languages.any { it.key == lang }) lang else "All"
    fun matches(r: JSONObject) = (chosen == "All" || r.optString("language") == chosen) &&
        q.trim().split(' ').filter { it.isNotBlank() }.all { w -> r.optString("title").contains(w, ignoreCase = true) }
    val hits = rows.filter(::matches).sortedBy { it.optString("title") }
    val more = if (q.isBlank()) emptyList() else others.filter(::matches).sortedBy { it.optString("title") }
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.padding(top = 16.dp).navigationBarsPadding().imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Which book is this?", style = MaterialTheme.typography.titleLarge, color = Navy)
                    Muted("New barcode $code")
                }
                TextButton(enabled = !busy, onClick = onSkip) { Text(skipText) }
            }
            note?.let { Text(it, color = Navy, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp)) }
            problem?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp)) }
            if (languages.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoyalChip("All ${rows.size}", chosen == "All") { onLang("All") }
                languages.forEach { (l, n) -> RoyalChip("$l $n", chosen == l) { onLang(l) } }
            }
            OutlinedTextField(q, { q = it }, placeholder = { Text("Type part of the title") }, singleLine = true, shape = RoundedCornerShape(28.dp),
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Navy) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(hits, key = { it.optString("book_id") }) { PickRow(it, null, busy) { onPick(it) } }
                if (more.isNotEmpty()) item { Muted("Already have another barcode") }
                items(more, key = { it.optString("book_id") }) { PickRow(it, "Adds a second barcode", busy) { onPick(it) } }
                if (hits.isEmpty() && more.isEmpty()) item {
                    Muted(if (rows.isEmpty()) "Every title here already has a barcode." else "No title without a barcode matches. Clear the search or choose All.")
                }
            }
        }
    }
}

@Composable
private fun PickRow(row: JSONObject, extra: String?, busy: Boolean, onPick: () -> Unit) {
    Surface(onClick = onPick, enabled = !busy, shape = RoundedCornerShape(14.dp), color = Color.White, border = BorderStroke(0.8.dp, GoldSoft)) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BookTile(row.optString("title"), row.optString("language"), size = 48.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(row.optString("title"), color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LanguagePill(row.optString("language"))
                    val price = maxOf(effectivePricePaise(row), maxPricePaise(row))
                    if (price > 0) Muted(formatRupees(price))
                }
                extra?.let { Muted(it) }
            }
        }
    }
}

/** Selling: an unknown barcode asks once which book it is; the sale goes on and every stall knows it afterwards. */
@Composable
internal fun WhichBookDialog(session: LiveSession, code: String, canAddSecond: Boolean, onClose: () -> Unit, onLinked: (JSONObject) -> Unit) {
    var lang by remember { mutableStateOf("All") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val here = session.stallStock.filter { it.optInt("quantity") > 0 }
    BackHandler { if (!busy) onClose() }
    run {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { } }) {
            WhichBookPanel(code, "Pick it once. It is added to the bill, and every stall can scan it from now on.", here.filter(::hasNoBarcode),
                if (canAddSecond) here.filterNot(::hasNoBarcode) else emptyList(), lang, { lang = it }, busy, problem, "Not now", onClose, onPick = { row ->
                    busy = true; problem = null
                    scope.launch {
                        try { linkBarcode(session, row, code); onLinked(row) }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { problem = e.message ?: "Could not save. Try again." }
                        finally { busy = false }
                    }
                }, modifier = Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.86f))
        }
    }
}

/** Walk along the shelf: scan, tap the title, scan the next one. The camera stays open; stop and go on any time. */
@Composable
internal fun ScanRound(session: LiveSession, place: JSONObject, onClose: () -> Unit) {
    val id = place.optString("id")
    val here = session.stock.filter { it.optString("location_id") == id && it.optInt("quantity") > 0 }
    // book_id -> code linked in this round; also what makes the screen redraw after a link.
    val linked = remember(id) { mutableStateMapOf<String, String>() }
    var last by remember(id) { mutableStateOf<Pair<JSONObject, String>?>(null) }
    var code by remember(id) { mutableStateOf<String?>(null) }
    var wrong by remember(id) { mutableStateOf<JSONObject?>(null) } // the code is on a title that is not at this place
    var info by remember(id) { mutableStateOf<Pair<Boolean, String>?>(null) }
    var problem by remember(id) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var lang by remember(id) { mutableStateOf("All") }
    var typed by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val feedback = rememberScanFeedback()
    val left = here.filter { it.optString("book_id") !in linked && hasNoBarcode(it) }
    val done = here.size - left.size
    val mayMove = session.isSuperAdmin || session.isGodownKeeper

    fun work(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { val m = e.message ?: "Connection failed"; if (code != null) problem = m else info = false to m; feedback.error() }
            finally { busy = false }
        }
    }

    fun onScan(raw: String) {
        val c = codeOf(raw)
        if (busy || code != null || typed != null || c == last?.second) return
        if (c.length < 4) { info = false to "Too short for a barcode"; return }
        work {
            val hit = try { JSONObject(request("/barcodes/$c", session.token)) } catch (e: ApiError) { if (e.status == 404) null else throw e }
            val mine = hit?.let { h -> here.firstOrNull { it.optString("book_id") == h.optString("book_id") } }
            when {
                mine != null -> { info = true to "Already done: ${mine.optString("title")} (${mine.optString("language")})"; feedback.success() }
                hit != null && !mayMove -> { info = false to "This barcode is on ${hit.optString("title")}, which is not here. Ask the admin."; feedback.error() }
                else -> { wrong = hit; problem = null; info = null; code = c; feedback.success() }
            }
        }
    }

    BackHandler { if (!busy) { if (code != null) code = null else if (typed != null) typed = null else onClose() } }
    ScannerFrame("Scan round", "${place.optString("name")} • $done of ${here.size} titles have a barcode", if (here.isEmpty()) 0f else done.toFloat() / here.size, onClose, ::onScan,
        over = {
            code?.let { c ->
                WhichBookPanel(c, wrong?.let { "It is now on ${it.optString("title")} (${it.optString("language")}), which is not at this place. Picking a book moves it." },
                    left, here.filter { it !in left }, lang, { lang = it }, busy, problem, "Skip", { code = null }, onPick = { row ->
                        work {
                            linkBarcode(session, row, c, move = wrong != null)
                            linked[row.optString("book_id")] = c
                            last = row to c; code = null; wrong = null; info = null
                            feedback.success()
                        }
                    }, modifier = Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.8f))
            }
        }) {
                last?.let { (row, c) ->
                    Surface(shape = RoundedCornerShape(16.dp), color = Color.White) {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = com.iskcon.bbt.ui.theme.Success)
                            Text("${row.optString("title")} (${row.optString("language")})", color = Navy, fontWeight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                            TextButton(enabled = !busy, onClick = { work { unlinkBarcode(session, c); linked.remove(row.optString("book_id")); last = null; info = true to "Undone. Scan it again." } }) { Text("Undo", color = Danger) }
                        }
                    }
                }
                Surface(color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(50)) {
                    Text(info?.second ?: if (left.isEmpty()) "All titles here have a barcode" else "Scan the next book", color = Color.White, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
                }
                TypeNumber(typed, { typed = it }, ::onScan)
                SaffronButton(text = if (linked.isEmpty()) "Done" else "Done • ${linked.size} linked now", enabled = !busy, onClick = onClose)
    }
}

/** One title chosen in a list: scan its barcode, and back to the same spot in the list. */
@Composable
internal fun ScanOneBook(session: LiveSession, row: JSONObject, onClose: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<String?>(null) }
    var other by remember { mutableStateOf<Pair<JSONObject, String>?>(null) } // the code already sits on another title
    var typed by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val feedback = rememberScanFeedback()

    fun work(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { info = e.message ?: "Connection failed"; feedback.error() }
            finally { busy = false }
        }
    }
    fun save(c: String, move: Boolean) = work { linkBarcode(session, row, c, move); feedback.success(); onClose() }
    fun onScan(raw: String) {
        val c = codeOf(raw)
        if (busy || other != null || typed != null) return
        if (c.length < 4) { info = "Too short for a barcode"; return }
        work {
            val hit = try { JSONObject(request("/barcodes/$c", session.token)) } catch (e: ApiError) { if (e.status == 404) null else throw e }
            if (hit != null && hit.optString("book_id") != row.optString("book_id")) { other = hit to c; feedback.error() }
            else { if (hit == null) linkBarcode(session, row, c); feedback.success(); onClose() }
        }
    }
    BackHandler { if (!busy) { if (other != null) other = null else if (typed != null) typed = null else onClose() } }
    ScannerFrame(row.optString("title"), row.optString("language") + " • scan its barcode", null, onClose, ::onScan) {
        val taken = other
        if (taken != null) Surface(shape = RoundedCornerShape(16.dp), color = Color.White) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("This barcode is on another book", color = Navy, style = MaterialTheme.typography.titleMedium)
                Text("${taken.first.optString("title")} (${taken.first.optString("language")})", color = Navy, fontWeight = FontWeight.SemiBold)
                info?.let { Text(it, color = Danger) }
                Row {
                    TextButton(enabled = !busy, onClick = { save(taken.second, move = true) }) { Text("Move it to this book", color = Danger) }
                    TextButton(enabled = !busy, onClick = { other = null; info = null }) { Text("Scan again") }
                }
            }
        } else {
            info?.let { Surface(color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(50)) { Text(it, color = Color.White, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) } }
            TypeNumber(typed, { typed = it }, ::onScan)
        }
    }
}

@Composable
private fun TypeNumber(typed: String?, onTyped: (String?) -> Unit, onScan: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(typed != null) { if (typed != null) focus.requestFocus() }
    if (typed != null) OutlinedTextField(typed, onTyped, placeholder = { Text("Barcode number, then Done") }, singleLine = true, shape = RoundedCornerShape(28.dp),
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onTyped(null); onScan(typed) }), modifier = Modifier.fillMaxWidth().focusRequester(focus))
    else TextButton(onClick = { onTyped("") }) { Text("Barcode not reading? Type the number", color = GoldSoft) }
}

/** Full-screen camera with a title bar, a torch and room for buttons below; [over] is drawn on top of everything. */
@Composable
private fun ScannerFrame(title: String, sub: String, progress: Float?, onClose: () -> Unit, onCode: (String) -> Unit, over: @Composable BoxScope.() -> Unit = {}, bottom: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        if (granted) { CameraPreview(onCamera = { camera = it }, onCode = onCode); ScanOverlay(Modifier.fillMaxSize()) }
        else Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Camera permission is needed to scan books.", color = Color.White)
            OutlinedButton(onClick = { ask.launch(Manifest.permission.CAMERA) }) { Text("Allow camera", color = GoldSoft) }
        }
        Column(Modifier.fillMaxWidth().background(NavyDeep.copy(alpha = 0.92f)).statusBarsPadding().padding(start = 4.dp, end = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, maxLines = 2)
                    Text(sub, color = GoldSoft, style = MaterialTheme.typography.bodyMedium)
                }
                IconButton(enabled = camera?.cameraInfo?.hasFlashUnit() == true, onClick = { torch = !torch; camera?.cameraControl?.enableTorch(torch) }) {
                    Icon(if (torch) Icons.Filled.FlashOn else Icons.Filled.FlashOff, contentDescription = "Torch", tint = if (torch) Gold else Color.White)
                }
            }
            if (progress != null) LinearProgressIndicator(progress = { progress }, color = Gold, trackColor = Color.White.copy(alpha = 0.2f), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp))
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), content = bottom)
        over()
    }
}
