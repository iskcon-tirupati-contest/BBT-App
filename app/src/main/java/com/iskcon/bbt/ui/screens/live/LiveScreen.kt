package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.Crossfade

import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.R
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun LiveScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("live_pending", 0) }
    val authPrefs = remember { context.getSharedPreferences("bbt_auth", 0) }
    val scope = rememberCoroutineScope()
    val session = remember { LiveSession() }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var restoring by remember { mutableStateOf(true) }

    fun saveAuth() {
        authPrefs.edit()
            .putString("token", session.token)
            .putString("id", session.actorId)
            .putString("role", session.role)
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
                }
            } finally {
                session.busy = false
            }
        }
    }

    suspend fun refreshCore() {
        session.locations = rows(request("/locations", session.token))
        // Sellers assigned to exactly one stall never have to pick it.
        if (session.stallId.isEmpty() && session.canSellRole) session.stallLocations.singleOrNull()?.let { session.stallId = it.optString("id") }
        if (session.stallId.isNotEmpty() && session.stallLocations.none { it.optString("id") == session.stallId }) session.stallId = ""
        session.stock = rows(request("/stock", session.token))
        session.transfers = rows(request("/transfers", session.token))
        session.books = rows(request("/books", session.token))
        session.shifts = rows(request("/shifts", session.token))
        session.qrs = rows(request("/payment-qr-codes", session.token))
        session.directory = runCatching { rows(request("/locations/directory", session.token)) }.getOrDefault(session.locations)
        session.razorpayEnabled = runCatching { JSONObject(request("/payments/config", session.token)).optBoolean("razorpay") }.getOrDefault(false)
        if (session.isSuperAdmin) {
            session.staff = rows(request("/staff", session.token))
            session.overview = JSONObject(request("/admin/overview", session.token))
        }
        try {
            session.applyMe(JSONObject(request("/me", session.token)))
        } catch (_: Exception) {
            // /me may lag behind login response fields
        }
        if (session.isSuperAdmin && session.staff.isEmpty()) {
            session.staff = rows(request("/staff", session.token))
            session.overview = JSONObject(request("/admin/overview", session.token))
        }
    }

    suspend fun refreshDashboard() {
        if (session.isSuperAdmin || session.isGodownKeeper) return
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
        refreshDashboard()
    }

    fun logout() {
        run {
            try {
                request("/auth/logout", session.token, JSONObject())
            } catch (_: Exception) {
            }
            clearAuth()
            session.clearSessionData()
            username = ""
            password = ""
        }
    }

    suspend fun submit(path: String, body: JSONObject): JSONObject {
        if (session.pending.isNotEmpty()) throw IllegalStateException("Resolve pending transaction first")
        val saved = JSONObject().put("path", path).put("actor", session.actorId).put("payload", body)
        if (!prefs.edit().putString("body", saved.toString()).commit()) {
            throw IllegalStateException("Unable to save request")
        }
        session.pending = saved.toString()
        val result = try {
            request(path, session.token, body)
        } catch (e: ApiError) {
            // The server answered and rolled back: nothing was recorded, so nothing needs retrying.
            prefs.edit().remove("body").commit()
            session.pending = ""
            throw e
        }
        if (!prefs.edit().remove("body").commit()) {
            throw IllegalStateException("Request accepted; retry safely")
        }
        session.pending = ""
        return JSONObject(result)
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
                if (p.optString("path") == "/sales") session.cart.clear()
                refreshAll()
            }
        },
        discard = { clearPending(); session.message = "Request discarded" }
    )

    LaunchedEffect(Unit) {
        session.pending = prefs.getString("body", "") ?: ""
        val savedToken = authPrefs.getString("token", "").orEmpty()
        if (savedToken.isNotEmpty() && session.token.isEmpty()) {
            session.token = savedToken
            session.actorId = authPrefs.getString("id", "").orEmpty()
            session.role = authPrefs.getString("role", "").orEmpty()
            session.username = authPrefs.getString("username", "").orEmpty()
            session.displayName = authPrefs.getString("displayName", "").orEmpty()
            session.employeeCode = authPrefs.getString("employeeCode", "").orEmpty()
            try {
                refreshAll()
                saveAuth()
            } catch (e: Exception) {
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

    if (restoring) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text("Starting BBT Tirupati…")
        }
        return
    }

    if (session.token.isEmpty()) {
        LoginPane(
            username = username,
            password = password,
            busy = session.busy,
            message = session.message,
            onUsername = { username = it },
            onPassword = { password = it },
            onLogin = {
                run {
                    val user = username.trim()
                    val pass = password.trim()
                    val r = JSONObject(
                        request(
                            "/auth/login",
                            body = JSONObject().put("username", user).put("password", pass)
                        )
                    )
                    session.applyLogin(r)
                    saveAuth()
                    username = user
                    password = ""
                    refreshAll()
                }
            }
        )
        return
    }

    if (session.isSuperAdmin) {
        AdminShell(
            session = session,
            run = ::run,
            submit = { path, body -> submit(path, body) },
            refreshAll = { refreshAll() },
            pending = pendingActions,
            onLogout = { logout() }
        )
        return
    }
    if (session.isGodownKeeper) {
        GodownShell(
            session = session,
            run = ::run,
            submit = { path, body -> submit(path, body) },
            refreshAll = { refreshAll() },
            pending = pendingActions,
            onLogout = { logout() }
        )
        return
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        topBar = {
            Column {
                val d = session.dashboard
                BrandBar(
                    title = if (session.stallId.isEmpty()) "BBT Tirupati" else session.locationName(session.stallId),
                    subtitle = d?.let { "Today ${formatRupees(it.optLong("todayStallSalesPaise"))} • ${it.optInt("todayBooksDistributed")} books" }
                ) {
                    when {
                        session.stallId.isEmpty() -> StatusChip("Pick stall", Tone.Warn)
                        session.openShift == null -> StatusChip("No shift", Tone.Bad)
                        !session.assignedToShift -> StatusChip("Not on shift", Tone.Warn)
                        else -> StatusChip("Shift open", Tone.Good)
                    }
                }
                PendingBanner(session, pendingActions)
            }
        },
        bottomBar = {
            NavigationBar {
                listOf(
                    Triple(LiveTab.Sell, Icons.Filled.PointOfSale, "Sell"),
                    Triple(LiveTab.Stock, Icons.Filled.Inventory, "Stock"),
                    Triple(LiveTab.Reports, Icons.Filled.Assessment, "Sales"),
                    Triple(LiveTab.Me, Icons.Filled.Person, "Me")
                ).forEach { (tab, icon, label) ->
                    NavigationBarItem(
                        selected = session.selectedTab == tab,
                        onClick = { session.selectedTab = tab },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (session.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Crossfade(targetState = session.selectedTab, modifier = Modifier.weight(1f), label = "sellerTab") { tab ->
            when (tab) {
                LiveTab.Me -> MeTab(
                    session = session,
                    onSelectStall = { id ->
                        session.stallId = id
                        session.cart.clear()
                        run { refreshDashboard() }
                    },
                    onRefresh = { run { refreshAll() } },
                    onGoReports = { section ->
                        LiveReportsBridge.open(section)
                        session.selectedTab = LiveTab.Reports
                    },
                    onLogout = { logout() }
                )
                LiveTab.Sell -> SellTab(
                    session = session,
                    run = ::run,
                    submit = { path, body -> submit(path, body) },
                    refreshAll = { refreshAll() },
                    onSubmitSale = { body ->
                        run {
                            val response = submit("/sales", body)
                            session.message =
                                "Sale recorded: ${response.optString("id")} • ${formatRupees(response.optLong("totalPaise"))}"
                            session.cart.clear()
                            refreshAll()
                            LiveSellBridge.lastSaleResponse = response
                        }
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
}

@Composable
private fun LoginPane(
    username: String,
    password: String,
    busy: Boolean,
    message: String,
    onUsername: (String) -> Unit,
    onPassword: (String) -> Unit,
    onLogin: () -> Unit
) {
    var passwordVisible by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(R.drawable.bbt_logo),
            contentDescription = "BBT",
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(140.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text("BBT Tirupati", style = MaterialTheme.typography.headlineMedium)
        Text(
            "ISKCON Tirupati · Inventory & Sales",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            username,
            onUsername,
            label = { Text("Username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            password,
            onPassword,
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (passwordVisible) "Hide password" else "Show password"
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        Button(enabled = !busy && username.isNotBlank() && password.isNotBlank(), onClick = onLogin, modifier = Modifier.fillMaxWidth()) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text("Login")
        }
        if (message.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(message, color = MaterialTheme.colorScheme.error)
        }
    }
}

/** Tiny bridges so tabs can share one-shot navigation hints without ViewModel. */
object LiveReportsBridge {
    var initialSection by mutableStateOf(ReportsSection.SalesHistory)
    var navTick by mutableStateOf(0)
    fun open(section: ReportsSection) {
        initialSection = section
        navTick++
    }
}

object LiveSellBridge {
    var lastSaleResponse by mutableStateOf<JSONObject?>(null)
}
