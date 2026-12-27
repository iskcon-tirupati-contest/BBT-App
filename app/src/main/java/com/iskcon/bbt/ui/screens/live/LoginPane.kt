package com.iskcon.bbt.ui.screens.live

import android.app.Activity
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.iskcon.bbt.OtpInbox
import com.iskcon.bbt.R
import com.iskcon.bbt.ui.theme.Cream
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.NavyMid
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay
import org.json.JSONObject

/** Login by username + password, or by mobile number + WhatsApp code when the server can send it. */
@Composable
internal fun LoginPane(session: LiveSession, run: (suspend () -> Unit) -> Unit, onLoggedIn: suspend (JSONObject) -> Unit) {
    var otpOn by remember { mutableStateOf(false) }
    var way by remember { mutableIntStateOf(0) } // 0 username, 1 mobile
    LaunchedEffect(Unit) { runCatching { otpOn = JSONObject(request("/auth/options")).optBoolean("otp") } }

    // Keyboard open: the logo shrinks and the page scrolls to the end, so the Login button is always in view.
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val scroll = rememberScrollState()
    LaunchedEffect(keyboard, scroll.maxValue) { if (keyboard) scroll.animateScrollTo(scroll.maxValue) }
    val logo by animateDpAsState(if (keyboard) 84.dp else 210.dp, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow), label = "logoSize")

    // A new error shakes the card once.
    val shake = remember { Animatable(0f) }
    LaunchedEffect(session.message) {
        if (session.message.isNotEmpty()) { shake.snapTo(1f); shake.animateTo(0f, tween(450, easing = LinearEasing)) }
    }

    // White clock and battery icons on the navy background, only while this screen is open.
    val view = LocalView.current
    DisposableEffect(view) {
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        val before = bars?.isAppearanceLightStatusBars
        bars?.isAppearanceLightStatusBars = false
        onDispose { if (before != null) bars.isAppearanceLightStatusBars = before }
    }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(NavyDeep, Navy, NavyMid)))) {
        GoldenDust(Modifier.matchParentSize())
        Column(
            Modifier
                .fillMaxSize()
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
            val logoScale by animateFloatAsState(if (shown) 1f else 0.4f, spring(dampingRatio = 0.5f, stiffness = 120f), label = "logo")
            val breath by rememberInfiniteTransition(label = "breath").animateFloat(
                0f, 1f, infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b"
            )
            Box(Modifier.size(logo), contentAlignment = Alignment.Center) {
                RotatingMandala(Modifier.matchParentSize(), color = Gold, periodMs = 40000, alpha = 0.22f)
                Image(
                    painter = painterResource(R.drawable.bbt_logo), contentDescription = "BBT", contentScale = ContentScale.Fit,
                    modifier = Modifier.size(logo * 0.65f).graphicsLayer {
                        val k = logoScale * (1f + 0.025f * breath)
                        scaleX = k; scaleY = k; alpha = logoScale.coerceIn(0f, 1f)
                    }.clip(RoundedCornerShape(23)) // the picture has black corners
                )
            }
            AnimatedVisibility(!keyboard) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("BBT Tirupati", style = MaterialTheme.typography.headlineLarge, color = Color.White, modifier = Modifier.staggerIn(2, 90))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp).staggerIn(3, 90)) {
                        Box(Modifier.width(36.dp).height(1.dp).background(Gold))
                        Text("Book Distribution POS", color = GoldSoft, style = MaterialTheme.typography.titleMedium, letterSpacing = 1.5.sp)
                        Box(Modifier.width(36.dp).height(1.dp).background(Gold))
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Card(
                Modifier.fillMaxWidth().staggerIn(5, 90).graphicsLayer { translationX = sin(shake.value * 6 * PI).toFloat() * shake.value * 10.dp.toPx() },
                colors = CardDefaults.cardColors(containerColor = Cream),
                border = BorderStroke(1.dp, Gold.copy(alpha = 0.6f)),
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(Modifier.padding(20.dp)) {
                    if (otpOn) {
                        RoyalSegmented(listOf("Username", "Mobile number"), way, { if (!session.busy) { way = it; session.message = "" } })
                        Spacer(Modifier.height(14.dp))
                    }
                    AnimatedContent(if (otpOn) way else 0, transitionSpec = { slideSteps(targetState > initialState) }, label = "way") { w ->
                        if (w == 1) MobileLogin(session, run, onLoggedIn) else PasswordLogin(session, run, onLoggedIn)
                    }
                    var lastError by remember { mutableStateOf("") } // stays readable while it folds away
                    if (session.message.isNotEmpty()) lastError = session.message.substringBefore(" (HTTP")
                    AnimatedVisibility(session.message.isNotEmpty()) {
                        Text(lastError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
            AnimatedVisibility(!keyboard) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.staggerIn(8, 90)) {
                    Spacer(Modifier.height(16.dp))
                    Text("ISKCON Tirupati", color = GoldSoft.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium, letterSpacing = 2.sp)
                    val uri = LocalUriHandler.current
                    TextButton(onClick = { runCatching { uri.openUri("$LIVE_API_BASE/privacy") } }) {
                        Text("Privacy policy · Terms", color = GoldSoft.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

/** Next step comes from the right, the one before from the left; the card grows or shrinks to fit. */
private fun slideSteps(forward: Boolean): ContentTransform {
    val dir = if (forward) 1 else -1
    return (slideInHorizontally(tween(340, easing = FastOutSlowInEasing)) { w -> dir * w / 3 } + fadeIn(tween(280, delayMillis = 60))) togetherWith
        (slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { w -> -dir * w / 3 } + fadeOut(tween(160)))
}

/** Small golden lights that rise slowly behind the login card. */
@Composable
private fun GoldenDust(modifier: Modifier) {
    val p by rememberInfiniteTransition(label = "dust").animateFloat(0f, 1f, infiniteRepeatable(tween(24000, easing = LinearEasing)), label = "p")
    Canvas(modifier) {
        for (i in 0 until 18) {
            val seed = (i * 0.618f) % 1f
            val y = ((seed * 7f) % 1f + p * (1 + i % 2)) % 1f // whole laps only, so the loop has no jump
            val sway = sin((p * 2 + seed) * 2 * PI).toFloat() * 14.dp.toPx()
            val fade = sin(y * PI).toFloat()
            drawCircle(
                GoldSoft.copy(alpha = 0.38f * fade), radius = (1.2f + 2.2f * ((seed * 5f) % 1f)).dp.toPx(),
                center = Offset(size.width * ((seed * 3f + i * 0.13f) % 1f) + sway, size.height * (1f - y))
            )
        }
    }
}

@Composable
private fun LoginButton(text: String, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Spacer(Modifier.height(16.dp))
    SaffronButton(text, enabled = enabled, onClick = onClick, icon = null, height = 48.dp, busy = busy)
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
    Column {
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
}

@Composable
private fun MobileLogin(session: LiveSession, run: (suspend () -> Unit) -> Unit, onLoggedIn: suspend (JSONObject) -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var mobile by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var arrived by remember { mutableStateOf("") } // from WhatsApp, not shown yet
    var codeStep by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var sentAt by remember { mutableLongStateOf(0L) }
    var wait by remember { mutableIntStateOf(0) }
    LaunchedEffect(sentAt) { if (sentAt > 0) { wait = 30; while (wait > 0) { delay(1000); wait-- } } }

    fun send() = run {
        arrived = ""
        OtpInbox.expect(context) // before the message is sent, or WhatsApp offers only "Copy code"
        val asked = System.currentTimeMillis()
        request("/auth/otp/send", body = JSONObject().put("mobile", mobile))
        code = ""
        sentAt = asked
        codeStep = true
    }
    fun verify(c: String) = run {
        val r = try {
            JSONObject(request("/auth/otp/verify", body = JSONObject().put("mobile", mobile).put("code", c)))
        } catch (e: ApiError) {
            if (e.status == 400) code = "" // wrong code: empty boxes for the next try. After a network problem the code stays.
            throw e
        }
        done = true
        focus.clearFocus()
        delay(700) // the boxes turn green
        try { onLoggedIn(r) } catch (e: Exception) { done = false; code = ""; throw e } // the code is used up: ask for a new one
    }
    WhatsAppCode(sentAt) { arrived = it }
    // The code can arrive before the server's own answer, so it waits here until the boxes are ready.
    LaunchedEffect(arrived, codeStep, session.busy) {
        if (arrived.isEmpty() || !codeStep || session.busy || done) return@LaunchedEffect
        val c = arrived
        for (n in 1..6) { code = c.take(n); delay(80) }
        arrived = ""
        verify(c)
    }
    BackHandler(codeStep && !session.busy) { codeStep = false; session.message = "" }

    AnimatedContent(codeStep, transitionSpec = { slideSteps(targetState) }, label = "step") { enter ->
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (!enter) {
                OutlinedTextField(
                    mobile,
                    { v -> mobile = v.filter { it.isDigit() }.replace(Regex("^(0091|91|0)(?=\\d{10}$)"), "").take(10) },
                    label = { Text("WhatsApp number") }, prefix = { Text("+91  ") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (validMobile(mobile) && !session.busy) send() }),
                    modifier = Modifier.fillMaxWidth()
                )
                // WhatsApp's terms for codes without a tap: people must know that the code fills in by itself.
                Text("The code fills in by itself", color = Muted2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 6.dp))
                LoginButton("Get code on WhatsApp", session.busy, validMobile(mobile)) { send() }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("+91 ${mobile.take(5)} ${mobile.drop(5)}", color = Navy, style = MaterialTheme.typography.titleMedium)
                    TextButton(enabled = !session.busy, onClick = { codeStep = false; session.message = "" }) { Text("Change") }
                }
                CodeBoxes(code, done, enabled = !session.busy && !done && arrived.isEmpty()) { v ->
                    code = v
                    if (v.length == 6 && !session.busy) verify(v)
                }
                LoginButton(if (done) "Welcome" else "Login", session.busy && !done, code.length == 6) { if (!done && !session.busy) verify(code) }
                TextButton(enabled = wait == 0 && !session.busy, onClick = { send() }) { Text(if (wait > 0) "Send again in $wait s" else "Send again") }
            }
        }
    }
}

/** Six boxes over one hidden text field, so typing, deleting and pasting work as usual. */
@Composable
private fun CodeBoxes(code: String, done: Boolean, enabled: Boolean, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(350); runCatching { focus.requestFocus() } } // after the slide, so the keyboard does not make it stutter
    BasicTextField(
        value = TextFieldValue(code, TextRange(code.length)),
        onValueChange = { v -> val d = v.text.filter { it.isDigit() }.take(6); if (enabled && d != code) onChange(d) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        singleLine = true,
        modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "6-digit code" },
        decorationBox = { hiddenField ->
            Box {
                Box(Modifier.matchParentSize().alpha(0f)) { hiddenField() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    repeat(6) { i -> CodeBox(code.getOrNull(i), active = i == code.length && !done, done = done, index = i, Modifier.weight(1f)) }
                }
            }
        }
    )
}

@Composable
private fun CodeBox(digit: Char?, active: Boolean, done: Boolean, index: Int, modifier: Modifier) {
    // On success the green runs through the boxes from left to right.
    val wave = tween<Color>(260, delayMillis = if (done) index * 55 else 0)
    val border by animateColorAsState(when { done -> Success; active -> Saffron; digit != null -> Navy; else -> Gold.copy(alpha = 0.5f) }, wave, label = "border")
    val fill by animateColorAsState(if (done) Success.copy(alpha = 0.12f) else Color.White, wave, label = "fill")
    val scale by animateFloatAsState(if (active) 1.06f else 1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), label = "scale")
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.height(52.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .background(fill, shape).border(if (active || done) 2.dp else 1.dp, border, shape),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            digit,
            transitionSpec = { (scaleIn(spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium), initialScale = 0.3f) + fadeIn(tween(120))) togetherWith fadeOut(tween(90)) },
            label = "digit"
        ) { d -> Text(d?.toString().orEmpty(), color = if (done) Success else Navy, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        if (active) {
            val blink by rememberInfiniteTransition(label = "caret").animateFloat(1f, 0f, infiniteRepeatable(tween(550), RepeatMode.Reverse), label = "c")
            Box(Modifier.width(2.dp).height(22.dp).graphicsLayer { alpha = blink }.background(Saffron))
        }
    }
}

/** Gives the code to the login screen: sent by WhatsApp itself or by its "Autofill" button, or from "Copy code" when the person comes back to the app. */
@Composable
private fun WhatsAppCode(sentAt: Long, onCode: (String) -> Unit) {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onCode)
    val filled = OtpInbox.code
    LaunchedEffect(filled) { if (filled.isNotEmpty()) { OtpInbox.code = ""; latest(filled) } }
    // The clipboard can be read only while this window has the focus.
    val focused = LocalWindowInfo.current.isWindowFocused
    var used by remember { mutableStateOf("") }
    LaunchedEffect(focused) {
        if (!focused || sentAt == 0L) return@LaunchedEffect
        val copied = runCatching {
            val board = context.getSystemService(ClipboardManager::class.java)
            // Only something copied after the code was asked for, so nothing else the person copied is touched.
            if ((board.primaryClipDescription?.timestamp ?: 0L) < sentAt) null else board.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
        }.getOrNull().orEmpty()
        if (copied.matches(Regex("\\d{6}")) && copied != used) { used = copied; latest(copied) }
    }
}
