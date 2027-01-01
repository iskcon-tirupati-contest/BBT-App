package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.AnimatedContent
import com.iskcon.bbt.ui.theme.NavyMid
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Gold
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Cream
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun LiveScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("live_pending", 0) }
    val offlinePrefs = remember { context.getSharedPreferences("live_offline", 0) }
    val authPrefs = remember { context.getSharedPreferences("bbt_auth", 0) }
    val scope = rememberCoroutineScope()
    val session = remember { LiveSession() }
    // Crash reports say which screen the person was on.
    androidx.compose.runtime.SideEffect {
        com.iskcon.bbt.CrashReporter.screen = when {
            session.token.isEmpty() -> "login"
            session.isSuperAdmin -> "admin:" + session.adminTab.name
            session.isGodownKeeper -> "godown:" + session.inventorySection.name
            else -> "seller:" + session.selectedTab.name
        }
    }
    // Send any crash saved from the last run (works before login too).
    LaunchedEffect(Unit) { runCatching { com.iskcon.bbt.CrashReporter.flush(context, session.token) } }
    var restoring by remember { mutableStateOf(true) }

    fun saveAuth() {
        authPrefs.edit()
            .putString("token", session.token)
            .putString("id", session.actorId)
            .putString("role", session.role)
            .putString("realRole", session.realRole)
            .putString("username", session.username)
            .putString("displayName", session.displayName)
            .putString("employeeCode", session.employeeCode)
            .apply()
    }

    fun clearAuth() {
        authPrefs.edit().clear().apply()
    }

    fun run(action: suspend () -> Unit) {
        if (session.busy) return
        session.busy = true
        session.message = ""
        scope.launch {
            try {
                action()
            } catch (e: Exception) {
                if (e is ApiError && e.status == 401 && session.token.isNotEmpty()) {
                    clearAuth()
                    session.clearSessionData()
                    session.message = "Session expired. Please login again."
                } else {
                    session.message = e.message ?: "Connection failed"
                    // Server refusals, network drops and our own user messages are expected; anything else is a bug.
                    if (e !is ApiError && e !is IllegalStateException && e !is java.io.IOException && e !is kotlinx.coroutines.CancellationException)
                        com.iskcon.bbt.CrashReporter.record(context, e)
                }
            } finally {
                session.busy = false
            }
        }
    }

    /** Everything the app needs, fetched in parallel (was one request after another). */
    suspend fun refreshCore(): Unit = kotlinx.coroutines.coroutineScope {
        val t = session.token
        val admin = session.isSuperAdmin
        // BBT admin (purchasing) needs only books, places and the purchasing summary.
        if (session.isBbtAdmin) {
            val books = async { rows(request("/books", t)) }
            val directory = async { rows(request("/locations/directory", t)) }
            val summary = async { runCatching { JSONObject(request("/purchasing/summary", t)) }.getOrNull() }
            val me = async { runCatching { JSONObject(request("/me", t)) }.getOrNull() }
            session.books = books.await()
            session.directory = directory.await()
            summary.await()?.let { session.purchasing = it }
            me.await()?.let { session.applyMe(it) }
            return@coroutineScope
        }
        // The stall manager needs only the people, the stalls and who works where.
        if (session.isAllocator) {
            val places = async { rows(request("/locations", t)) }
            val shifts = async { rows(request("/shifts", t)) }
            val people = async { rows(request("/staff", t)) }
            val me = async { runCatching { JSONObject(request("/me", t)) }.getOrNull() }
            session.locations = places.await(); session.shifts = shifts.await(); session.staff = people.await()
            me.await()?.let { session.applyMe(it) }
            return@coroutineScope
        }
        val purchasing = if (admin) async { runCatching { JSONObject(request("/purchasing/summary", t)) }.getOrNull() } else null
        val restock = if (admin) async { runCatching { JSONObject(request("/restocks", t)) }.getOrNull() } else null
        val joining = if (admin) async { runCatching { rows(request("/registrations", t)) }.getOrNull() } else null
        val extensions = if (admin) async { runCatching { rows(request("/extensions?status=pending", t)) }.getOrNull() } else null
        val locations = async { rows(request("/locations", t)) }
        val stock = async { rows(request("/stock", t)) }
        val transfers = async { rows(request("/transfers", t)) }
        val books = async { rows(request("/books", t)) }
        val shifts = async { rows(request("/shifts", t)) }
        val qrs = async { rows(request("/payment-qr-codes", t)) }
        val directory = async { runCatching { rows(request("/locations/directory", t)) }.getOrNull() }
        val config = async { runCatching { JSONObject(request("/payments/config", t)) }.getOrNull() }
        val me = async { runCatching { JSONObject(request("/me", t)) }.getOrNull() }
        val staff = if (admin) async { rows(request("/staff", t)) } else null
        val overview = if (admin) async { JSONObject(request("/admin/overview", t)) } else null

        session.locations = locations.await()
        // Sellers assigned to exactly one stall never have to pick it.
        if (session.stallId.isEmpty() && session.canSellRole) session.stallLocations.singleOrNull()?.let { session.stallId = it.optString("id") }
        if (session.stallId.isNotEmpty() && session.stallLocations.none { it.optString("id") == session.stallId }) session.stallId = ""
        session.stock = stock.await()
        session.transfers = transfers.await()
        session.books = books.await()
        session.shifts = shifts.await()
        session.qrs = qrs.await()
        session.directory = directory.await() ?: session.locations
        config.await().let { cfg ->
            session.razorpayEnabled = cfg?.optBoolean("razorpay") ?: false
            session.emiEnabled = cfg?.optBoolean("emi") ?: false
            if (cfg != null && cfg.has("discountMaxPct")) session.discountMaxPct = cfg.optInt("discountMaxPct", 10)
            if (cfg != null && cfg.has("emiMinPaise")) session.emiMinPaise = cfg.optLong("emiMinPaise", 300_000L)
        }
        staff?.let { session.staff = it.await() }
        overview?.let { session.overview = it.await() }
        purchasing?.await()?.let { session.purchasing = it }
        restock?.await()?.let { session.restock = it }
        joining?.await()?.let { session.registrations = it }
        extensions?.await()?.let { session.extensions = it }
        me.await()?.let { session.applyMe(it) } // /me may lag behind login response fields
        // Role became known only from /me: load the admin lists now (still in parallel).
        if (session.isSuperAdmin && session.staff.isEmpty()) {
            val s2 = async { rows(request("/staff", t)) }
            val o2 = async { JSONObject(request("/admin/overview", t)) }
            session.staff = s2.await()
            session.overview = o2.await()
        }
    }

    suspend fun refreshDashboard() {
        if (session.isSuperAdmin || session.isGodownKeeper || session.isAllocator) return
        if (session.stallId.isEmpty()) {
            session.dashboard = null
            session.incentiveEstimate = null
            return
        }
        session.dashboard = JSONObject(
            request(queryPath("/seller/dashboard", mapOf("locationId" to session.stallId)), session.token)
        )
        val shift = session.openShift
        if (shift != null && session.assignedToShift) {
            try {
                session.incentiveEstimate = JSONObject(
                    request(
                        queryPath("/incentives/estimate", mapOf("shiftId" to shift.getString("id"))),
                        session.token
                    )
                )
            } catch (_: Exception) {
                session.incentiveEstimate = null
            }
        } else {
            session.incentiveEstimate = null
        }
    }

    suspend fun refreshAll() {
        refreshCore()
        if (session.canSellRole) {
            // Today's allocated shift decides the stall: the worker never has to pick it.
            runCatching { refreshAttendance(session) }
            attendanceStall(session)?.let { id -> if (session.stallLocations.any { it.optString("id") == id }) session.stallId = id }
        }
        refreshDashboard()
        if (session.canSellRole) runCatching { refreshPayrollMe(session) }
        session.offline = false
        if (session.canSellRole) OfflineStore.saveCache(offlinePrefs, session)
        scope.launch { runCatching { com.iskcon.bbt.CrashReporter.flush(context, session.token) } }
    }

    /** Send offline sales; on success refresh so stock and totals come from the server again. */
    suspend fun syncOutbox() {
        if (OfflineStore.sync(offlinePrefs, session) > 0) {
            session.message = "Offline sales synced"
            runCatching { refreshAll() }
        }
    }

    fun logout() {
        run {
            try {
                request("/auth/logout", session.token, JSONObject())
            } catch (_: Exception) {
            }
            clearAuth()
            session.clearSessionData()
            runCatching { com.iskcon.bbt.Push.forget(context) }
        }
    }

    suspend fun submit(path: String, body: JSONObject): JSONObject {
        if (session.pending.isNotEmpty()) throw IllegalStateException("Resolve pending transaction first")
        val saved = JSONObject().put("path", path).put("actor", session.actorId).put("payload", body)
        if (!prefs.edit().putString("body", saved.toString()).commit()) {
            throw IllegalStateException("Unable to save request")
        }
        session.sending = true
        try {
            session.pending = saved.toString()
            val result = try {
                request(path, session.token, body)
            } catch (e: ApiError) {
                // The server answered and rolled back: nothing was recorded, so nothing needs retrying.
                prefs.edit().remove("body").commit()
                session.pending = ""
                throw e
            } catch (e: java.io.IOException) {
                // No network: a cash / stall-QR sale is kept on the phone and synced later (same requestId, never doubled).
                if (path != "/sales") throw e
                val queued = OfflineStore.enqueueSale(offlinePrefs, session, body)
                prefs.edit().remove("body").commit()
                session.pending = ""
                return queued
            }
            session.offline = false
            if (!prefs.edit().remove("body").commit()) {
                throw IllegalStateException("Request accepted; retry safely")
            }
            session.pending = ""
            return JSONObject(result)
        } finally {
            session.sending = false
        }
    }

    fun clearPending() {
        prefs.edit().remove("body").commit()
        session.pending = ""
    }
    val pendingActions = PendingActions(
        retry = {
            run {
                val p = JSONObject(session.pending)
                if (p.optString("actor") != session.actorId) throw IllegalStateException("Log in as the person who made this request to retry it")
                try {
                    request(p.getString("path"), session.token, p.getJSONObject("payload"))
                    session.message = "Request confirmed by server"
                } catch (e: ApiError) {
                    if (e.status == 401) throw e
                    session.message = "Server rejected it: ${e.message}"
                }
                clearPending()
                if (p.optString("path") == "/sales") session.clearCart()
                refreshAll()
            }
        },
        discard = { clearPending(); session.message = "Request discarded" }
    )

    // Background sync of offline sales every 15 s while someone is logged in.
    LaunchedEffect(session.token) {
        while (session.token.isNotEmpty()) {
            kotlinx.coroutines.delay(15000)
            if (!session.busy && session.outbox.any { it.optString("actor") == session.actorId && !it.has("error") }) runCatching { syncOutbox() }
        }
    }

    LaunchedEffect(Unit) {
        OfflineStore.load(offlinePrefs, session)
        session.pending = prefs.getString("body", "") ?: ""
        val savedToken = authPrefs.getString("token", "").orEmpty()
        if (savedToken.isNotEmpty() && session.token.isEmpty()) {
            session.token = savedToken
            session.actorId = authPrefs.getString("id", "").orEmpty()
            session.role = authPrefs.getString("role", "").orEmpty()
            session.realRole = authPrefs.getString("realRole", "").orEmpty()
            session.username = authPrefs.getString("username", "").orEmpty()
            session.displayName = authPrefs.getString("displayName", "").orEmpty()
            session.employeeCode = authPrefs.getString("employeeCode", "").orEmpty()
            try {
                refreshAll()
                saveAuth()
            } catch (e: Exception) {
                // No network at start-up: a seller keeps working from the last saved data instead of being logged out.
                if (OfflineStore.isNetwork(e) && session.canSellRole && OfflineStore.loadCache(offlinePrefs, session)) {
                    session.message = "No network: using data saved on this phone. Cash and stall-QR sales are kept and synced later."
                    restoring = false
                    return@LaunchedEffect
                }
                clearAuth()
                session.clearSessionData()
                if (e is ApiError && e.status == 401) {
                    session.message = "Session expired. Please login again."
                } else {
                    session.message = e.message ?: "Could not restore session"
                }
            }
        }
        restoring = false
    }

    NotificationsHost(session, ready = !restoring, run = ::run, refreshAll = { refreshAll() })

    if (restoring) {
        Column(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(NavyDeep, Navy, NavyMid))).statusBarsPadding(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
                RotatingMandala(Modifier.matchParentSize(), color = Gold, periodMs = 12000, alpha = 0.25f)
                BbtEmblem(Modifier.size(90.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text("BBT Tirupati", style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Text("Hare Krishna 🙏", color = GoldSoft, style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    if (session.token.isEmpty()) {
        LoginPane(session, ::run) { r ->
            session.applyLogin(r)
            saveAuth()
            refreshAll()
        }
        return
    }

    if (session.showNotifications) {
        NotificationsScreen(session) { session.showNotifications = false }
        return
    }

    if (session.showMyProfile) {
        MyProfileScreen(session, ::run) { session.showMyProfile = false }
        return
    }

    if (session.isSuperAdmin) {
        Box(Modifier.fillMaxSize()) {
            AdminShell(
                session = session,
                run = ::run,
                submit = { path, body -> submit(path, body) },
                refreshAll = { refreshAll() },
                pending = pendingActions,
                onLogout = { logout() }
            )
            ScanRoundHost(session, ::run)
        }
        return
    }
    if (session.isAllocator) {
        AllocatorShell(
            session = session,
            run = ::run,
            submit = { path, body -> submit(path, body) },
            refreshAll = { refreshAll() },
            pending = pendingActions,
            onLogout = { logout() }
        )
        return
    }
    if (session.isBbtAdmin) {
        PurchaseShell(
            session = session,
            run = ::run,
            submit = { path, body -> submit(path, body) },
            pending = pendingActions,
            onLogout = { logout() }
        )
        return
    }
    if (session.isGodownKeeper) {
        Box(Modifier.fillMaxSize()) {
            GodownShell(
                session = session,
                run = ::run,
                submit = { path, body -> submit(path, body) },
                refreshAll = { refreshAll() },
                pending = pendingActions,
                onLogout = { logout() }
            )
            ScanRoundHost(session, ::run)
        }
        return
    }

    var scanning by remember { mutableStateOf(false) }
    // No open shift of mine: Sell and Scan stay off and say why.
    val sellBlocked = session.shiftUnavailableReason
    fun go(tab: LiveTab) {
        if (tab == LiveTab.Sell && sellBlocked != null) session.message = sellBlocked
        else { session.message = ""; session.selectedTab = tab }
    }
    fun startScan() {
        if (sellBlocked != null) { session.message = sellBlocked; return }
        session.message = ""
        session.selectedTab = LiveTab.Sell
        LiveSellBridge.scanForOffer = false
        LiveSellBridge.scanResult = null
        scanning = true
    }
    // Checkout and payment use the whole screen.
    val inCheckout = session.selectedTab == LiveTab.Sell &&
        (LiveSellBridge.paying || (LiveSellBridge.showCart && session.cart.isNotEmpty() && sellBlocked == null))
    val submitSale: (JSONObject) -> Unit = { body ->
        run {
            val response = submit("/sales", body)
            session.clearCart()
            LiveSellBridge.showCart = false
            if (response.optBoolean("offline")) {
                session.message = "No network: sale saved on this phone, it will sync automatically"
            } else {
                session.message = "Sale recorded • ${formatRupees(response.optLong("totalPaise"))}"
                runCatching { refreshAll() }
            }
            LiveSellBridge.lastSaleResponse = response
        }
    }
    Box(Modifier.fillMaxSize().background(Cream)) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        containerColor = Cream,
        topBar = {
            Column {
                val d = session.dashboard
                if (session.selectedTab == LiveTab.Home) {
                    RoyalHeader {
                        NotificationBell(session)
                        IconButton(enabled = !session.busy, onClick = { run { refreshAll() } }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = GoldSoft)
                        }
                    }
                } else {
                    BrandBar(
                        title = when (session.selectedTab) {
                            LiveTab.Sell -> if (inCheckout) "Checkout" else "Sell Books"
                            LiveTab.Stock -> "Stall Stock"
                            else -> "Performance"
                        },
                        subtitle = if (session.stallId.isEmpty()) "Choose your stall on Home" else session.locationName(session.stallId) +
                            (d?.let { " • Today ${formatRupees(it.optLong("todayStallSalesPaise"))}" } ?: "")
                    ) {
                        when {
                            session.stallId.isEmpty() -> StatusChip("Pick stall", Tone.Warn)
                            session.openShift == null -> StatusChip("No shift", Tone.Bad)
                            !session.assignedToShift -> StatusChip("Not on shift", Tone.Warn)
                            else -> StatusChip("Shift open", Tone.Good)
                        }
                    }
                }
                PendingBanner(session, pendingActions)
                OutboxBanner(
                    session,
                    onSync = { run { if (session.outbox.isEmpty()) refreshAll() else syncOutbox() } },
                    onRemove = { OfflineStore.remove(offlinePrefs, session, it) }
                )
            }
        },
        bottomBar = {
            if (!inCheckout) RoyalNavBar(
                selected = session.selectedTab,
                cartCount = session.cart.sumOf { it.quantity },
                canSell = sellBlocked == null,
                toCheck = incomingChallans(session),
                onSelect = { go(it) },
                onScan = { startScan() }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (session.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Saffron, trackColor = GoldSoft)
            // Back from Sell / Stock / Sales returns to Home instead of closing the app.
            androidx.activity.compose.BackHandler(enabled = session.selectedTab != LiveTab.Home) { session.selectedTab = LiveTab.Home }
            AnimatedContent(targetState = session.selectedTab, modifier = Modifier.weight(1f), transitionSpec = { slideByOrder() }, label = "sellerTab") { tab ->
            when (tab) {
                LiveTab.Home -> HomeTab(
                    session = session,
                    onSelectStall = { id ->
                        session.stallId = id
                        session.clearCart()
                        run { refreshDashboard() }
                    },
                    onGo = { go(it) },
                    onGoReports = { section ->
                        LiveReportsBridge.open(section)
                        session.selectedTab = LiveTab.Reports
                    },
                    onLogout = { logout() },
                    onScan = { startScan() }
                )
                LiveTab.Sell -> SellTab(
                    session = session,
                    run = ::run,
                    submit = { path, body -> submit(path, body) },
                    refreshAll = { refreshAll() },
                    onSubmitSale = submitSale,
                    onOpenScanner = {
                        LiveSellBridge.scanResult = null
                        // Hide soft keyboard before the camera covers Sell, so it does not stay up over the book list.
                        scanning = true
                    }
                )
                LiveTab.Stock -> StockTab(
                    session = session,
                    run = ::run,
                    submit = { path, body -> submit(path, body) },
                    refreshAll = { refreshAll() }
                )
                LiveTab.Reports -> ReportsTab(
                    session = session,
                    run = ::run,
                    submit = { path, body -> submit(path, body) },
                    refreshAll = { refreshAll() }
                )
            }
            }
            if (session.message.isNotEmpty()) {
                Text(
                    session.message,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = scanning,
        enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut()
    ) {
        ScanScreen(
            result = LiveSellBridge.scanResult,
            cartBooks = session.cart.sumOf { it.quantity },
            cartTotal = formatRupees(session.cartEstimatePaise),
            onCode = { LiveSellBridge.scanQueue.add(it) },
            offerLeft = if (LiveSellBridge.scanForOffer) formatRupees(session.offerLeftPaise) else null,
            onClose = { scanning = false; LiveSellBridge.scanForOffer = false; if (session.cart.isNotEmpty()) LiveSellBridge.showCart = true }
        )
    }
    BarcodeBridge.ask?.let { a -> WhichBookDialog(session, a.code, a.canAddSecond, a.onClose, a.onLinked) }
    if (session.canSellRole) AttendanceHost(session = session, run = ::run, refreshAll = { refreshAll() })
    }
}

/** Tiny bridges so tabs can share one-shot navigation hints without ViewModel. */
object LiveReportsBridge {
    var initialSection by mutableStateOf(ReportsSection.Performance)
    var navTick by mutableStateOf(0)
    fun open(section: ReportsSection) {
        initialSection = section
        navTick++
    }
}

object LiveSellBridge {
    var lastSaleResponse by mutableStateOf<JSONObject?>(null)
    /** Codes from the camera scan screen, consumed by the Sell tab in order. */
    val scanQueue = mutableStateListOf<String>()
    var scanResult by mutableStateOf<ScanResult?>(null)
    /** The scanner was opened from "Available offers": scanned items are added free, not to the cart. */
    var scanForOffer by mutableStateOf(false)
    /** A payment screen (cash, UPI, mixed, EMI) is open. */
    var paying by mutableStateOf(false)
    /** Sell tab shows the cart review screen instead of the catalogue (opened from the cart bar or scanner Done). */
    var showCart by mutableStateOf(false)
}

/** The barcode scan round over the admin and godown screens. */
@Composable
private fun ScanRoundHost(session: LiveSession, run: (suspend () -> Unit) -> Unit) {
    BarcodeBridge.one?.let { row -> ScanOneBook(session, row) { BarcodeBridge.one = null } }
    val place = BarcodeBridge.round ?: return
    ScanRound(session, place) {
        BarcodeBridge.round = null
        BarcodeBridge.rounds++
        run { session.stock = rows(request("/stock", session.token)) }
    }
}
