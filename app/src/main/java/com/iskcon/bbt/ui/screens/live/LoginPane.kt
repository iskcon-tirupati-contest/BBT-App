package com.iskcon.bbt.ui.screens.live

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.os.BundleCompat
import com.google.android.gms.auth.api.phone.SmsRetriever
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import com.iskcon.bbt.R
import com.iskcon.bbt.ui.theme.Cream
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.NavyMid
import com.iskcon.bbt.ui.theme.Saffron
import kotlinx.coroutines.delay
import org.json.JSONObject

/** Login by username + password, or by mobile number + SMS code when the server has an SMS provider. */
@Composable
internal fun LoginPane(session: LiveSession, run: (suspend () -> Unit) -> Unit, onLoggedIn: suspend (JSONObject) -> Unit) {
    var otpOn by remember { mutableStateOf(false) }
    var way by remember { mutableIntStateOf(0) } // 0 username, 1 mobile
    LaunchedEffect(Unit) { runCatching { otpOn = JSONObject(request("/auth/options")).optBoolean("otp") } }

    // Keyboard open: the logo shrinks and the page scrolls to the end, so the Login button is always in view.
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val scroll = rememberScrollState()
    LaunchedEffect(keyboard, scroll.maxValue) { if (keyboard) scroll.animateScrollTo(scroll.maxValue) }
    val logo by animateDpAsState(if (keyboard) 84.dp else 230.dp, label = "logoSize")

    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(NavyDeep, Navy, NavyMid)))
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(scroll)
            .padding(horizontal = 24.dp, vertical = if (keyboard) 10.dp else 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val logoScale by animateFloatAsState(if (shown) 1f else 0.5f, spring(dampingRatio = 0.5f, stiffness = 120f), label = "logo")
        Box(Modifier.size(logo), contentAlignment = Alignment.Center) {
            RotatingMandala(Modifier.matchParentSize(), color = Gold, periodMs = 40000, alpha = 0.22f)
            Image(
                painter = painterResource(R.drawable.bbt_logo), contentDescription = "BBT", contentScale = ContentScale.Fit,
                modifier = Modifier.size(logo * 0.65f).graphicsLayer { scaleX = logoScale; scaleY = logoScale; alpha = logoScale.coerceIn(0f, 1f) }
            )
        }
        if (!keyboard) {
            Text("BBT Tirupati", style = MaterialTheme.typography.headlineLarge, color = Color.White, modifier = Modifier.staggerIn(2, 90))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp).staggerIn(3, 90)) {
                Box(Modifier.width(36.dp).height(1.dp).background(Gold))
                Text("Book Distribution POS", color = GoldSoft, style = MaterialTheme.typography.titleMedium, letterSpacing = 1.5.sp)
                Box(Modifier.width(36.dp).height(1.dp).background(Gold))
            }
            Spacer(Modifier.height(24.dp))
        } else Spacer(Modifier.height(8.dp))
        Card(
            Modifier.fillMaxWidth().staggerIn(5, 90),
            colors = CardDefaults.cardColors(containerColor = Cream),
            border = BorderStroke(1.dp, Gold.copy(alpha = 0.6f)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(20.dp)) {
                if (otpOn) {
                    RoyalSegmented(listOf("Username", "Mobile number"), way, { way = it; session.message = "" })
                    Spacer(Modifier.height(12.dp))
                }
                if (otpOn && way == 1) MobileLogin(session, run, onLoggedIn) else PasswordLogin(session, run, onLoggedIn)
                if (session.message.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(session.message, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (!keyboard) {
            Spacer(Modifier.height(16.dp))
            Text("ISKCON Tirupati", color = GoldSoft.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium, letterSpacing = 2.sp)
            val uri = LocalUriHandler.current
            TextButton(onClick = { runCatching { uri.openUri("$LIVE_API_BASE/privacy") } }) {
                Text("Privacy policy · Terms", color = GoldSoft.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun LoginButton(text: String, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Spacer(Modifier.height(16.dp))
    if (busy) Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Saffron) }
    else SaffronButton(text, enabled = enabled, onClick = onClick, icon = null)
}

@Composable
private fun PasswordLogin(session: LiveSession, run: (suspend () -> Unit) -> Unit, onLoggedIn: suspend (JSONObject) -> Unit) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val ready = username.isNotBlank() && password.isNotBlank()
    fun login() = run {
        onLoggedIn(JSONObject(request("/auth/login", body = JSONObject().put("username", username.trim()).put("password", password.trim()))))
    }
    OutlinedTextField(
        username, { username = it }, label = { Text("Username") }, singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        password, { password = it }, label = { Text("Password") }, singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (ready && !session.busy) login() }),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = if (visible) "Hide password" else "Show password")
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
    LoginButton("Login", session.busy, ready) { login() }
}

@Composable
private fun MobileLogin(session: LiveSession, run: (suspend () -> Unit) -> Unit, onLoggedIn: suspend (JSONObject) -> Unit) {
    val context = LocalContext.current
    var mobile by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var sent by remember { mutableIntStateOf(0) } // how many codes were sent
    var info by remember { mutableStateOf("") }
    var wait by remember { mutableIntStateOf(0) }
    LaunchedEffect(sent) { if (sent > 0) { wait = 30; while (wait > 0) { delay(1000); wait-- } } }

    fun send() = run {
        // Start listening first: a message that arrives earlier is not handed to the app.
        runCatching { SmsRetriever.getClient(context).startSmsUserConsent(null) }
        val r = JSONObject(request("/auth/otp/send", body = JSONObject().put("mobile", mobile.trim())))
        info = r.clean("message")
        code = ""
        sent++
    }
    fun verify(c: String) = run {
        onLoggedIn(JSONObject(request("/auth/otp/verify", body = JSONObject().put("mobile", mobile.trim()).put("code", c))))
    }
    // The phone asks "Allow BBT Tirupati to read the message?"; Allow fills the code and logs in.
    SmsCodeReader { c -> if (sent > 0) { code = c; if (!session.busy) verify(c) } }

    OutlinedTextField(
        mobile, { v -> mobile = v.filter { it.isDigit() || it == '+' || it == ' ' }.take(16); sent = 0; info = "" },
        label = { Text("Mobile number") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth()
    )
    if (sent == 0) LoginButton("Send code", session.busy, validMobile(mobile)) { send() }
    else {
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            code, { v -> code = v.filter { it.isDigit() }.take(6) }, label = { Text("6-digit code") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (code.length == 6 && !session.busy) verify(code) }),
            modifier = Modifier.fillMaxWidth()
        )
        if (info.isNotEmpty()) Text(info, color = Navy, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        LoginButton("Login", session.busy, code.length == 6) { verify(code) }
        TextButton(enabled = wait == 0 && !session.busy, onClick = { send() }) { Text(if (wait > 0) "Send again in $wait s" else "Send again") }
    }
}

/** Google's one-tap SMS consent: reads one message, only after the person allows it. Needs no SMS permission. */
@Composable
private fun SmsCodeReader(onCode: (String) -> Unit) {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onCode)
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringExtra(SmsRetriever.EXTRA_SMS_MESSAGE).orEmpty()
        Regex("(?<!\\d)\\d{6}(?!\\d)").find(text)?.value?.let { latest(it) }
    }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val extras = intent.extras ?: return
                if (intent.action != SmsRetriever.SMS_RETRIEVED_ACTION) return
                val status = BundleCompat.getParcelable(extras, SmsRetriever.EXTRA_STATUS, Status::class.java)
                if (status?.statusCode != CommonStatusCodes.SUCCESS) return
                val ask = BundleCompat.getParcelable(extras, SmsRetriever.EXTRA_CONSENT_INTENT, Intent::class.java) ?: return
                runCatching { consent.launch(ask) }
            }
        }
        // Exported because Google Play services sends it; SEND_PERMISSION keeps every other app out.
        ContextCompat.registerReceiver(context, receiver, IntentFilter(SmsRetriever.SMS_RETRIEVED_ACTION), SmsRetriever.SEND_PERMISSION, null, ContextCompat.RECEIVER_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
}
