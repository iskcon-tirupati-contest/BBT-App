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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Phone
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.iskcon.bbt.OtpInbox
import com.iskcon.bbt.R
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject

private val Plum = Color(0xFF3D0A3A)
private val PlumDeep = Color(0xFF26062A)
private val CreamTop = Color(0xFFFFE9BF)
private val CurveRise = 18.dp // the golden curve above the words at the bottom
private val TitleGold = Color(0xFFFFD166)
private val Cormorant = FontFamily(Font(R.font.cormorant_bold, FontWeight.Bold), Font(R.font.cormorant_italic, FontWeight.Medium, FontStyle.Italic))

/** Login by mobile number + WhatsApp code, or by username + password. Only the password when the server cannot send codes. */
@Composable
internal fun LoginPane(session: LiveSession, run: (suspend () -> Unit) -> Unit, onLoggedIn: suspend (JSONObject) -> Unit) {
    var otpOn by remember { mutableStateOf(true) }
    var way by remember { mutableIntStateOf(0) } // 0 mobile, 1 username
    LaunchedEffect(Unit) {
        // Asked again until the server answers, also after a start without network.
        while (true) {
            try { otpOn = JSONObject(request("/auth/options")).optBoolean("otp"); break } catch (e: CancellationException) { throw e } catch (_: Exception) { delay(4000) }
        }
    }

    // Keyboard open: the pictures fold away and the page scrolls to the end, so the Login button is always in view.
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val clock = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() // the title stays below it
    val scroll = rememberScrollState()
    LaunchedEffect(keyboard, scroll.maxValue) { if (keyboard) scroll.animateScrollTo(scroll.maxValue) }

    // A new error shakes the card once.
    val shake = remember { Animatable(0f) }
    LaunchedEffect(session.message) {
        if (session.message.isNotEmpty()) { shake.snapTo(1f); shake.animateTo(0f, tween(450, easing = LinearEasing)) }
    }

    // White clock and battery icons on the dark top, only while this screen is open.
    val view = LocalView.current
    DisposableEffect(view) {
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        val before = bars?.isAppearanceLightStatusBars
        bars?.isAppearanceLightStatusBars = false
        onDispose { if (before != null) bars.isAppearanceLightStatusBars = before }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to PlumDeep, 0.45f to Plum, 1f to PlumDeep))) {
        val full = maxHeight
        // The temple shows down to its first floor, or less when the title, the card and the words at the bottom need the room: the page always fits on one screen.
        val d = LocalDensity.current
        var middle by remember { mutableStateOf(340.dp) }
        var foot by remember { mutableStateOf(130.dp) }
        val heroHeight = minOf(full - middle - foot - 14.dp, maxWidth * 0.56f).coerceIn(150.dp, 440.dp)
        if (!keyboard) LoginSky(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = (foot - CurveRise).coerceAtLeast(0.dp)).height(230.dp).staggerIn(7, 90))
        GoldenDust(Modifier.matchParentSize())
        Column(
            Modifier.fillMaxSize().padding(top = if (keyboard) clock else 0.dp).imePadding().verticalScroll(scroll),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                Modifier.fillMaxWidth().then(if (keyboard) Modifier else Modifier.heightIn(min = full)),
                verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AnimatedVisibility(!keyboard) { LoginHero(heroHeight) }
                    if (keyboard) Spacer(Modifier.height(6.dp))
                    Column(Modifier.onSizeChanged { if (!keyboard) middle = with(d) { it.height.toDp() } }, horizontalAlignment = Alignment.CenterHorizontally) {
                        LoginTitle(emblem = !keyboard)
                        Spacer(Modifier.height(8.dp))
                        Card(
                            Modifier.padding(horizontal = 20.dp).widthIn(max = 460.dp).fillMaxWidth().staggerIn(5, 90)
                                .graphicsLayer { translationX = sin(shake.value * 6 * PI).toFloat() * shake.value * 10.dp.toPx() },
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF4E6)),
                            border = BorderStroke(1.dp, TitleGold.copy(alpha = 0.7f)),
                            shape = RoundedCornerShape(26.dp)
                        ) {
                            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                                if (otpOn) {
                                    LoginToggle(way) { if (!session.busy) { way = it; session.message = "" } }
                                    Spacer(Modifier.height(10.dp))
                                }
                                AnimatedContent(if (otpOn) way else 1, transitionSpec = { slideSteps(targetState > initialState) }, label = "way") { w ->
                                    if (w == 0) MobileLogin(session, run, onLoggedIn) else PasswordLogin(session, run, onLoggedIn)
                                }
                                var lastError by remember { mutableStateOf("") } // stays readable while it folds away
                                if (session.message.isNotEmpty()) lastError = session.message.substringBefore(" (HTTP")
                                AnimatedVisibility(session.message.isNotEmpty()) {
                                    Text(lastError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                                }
                            }
                        }
                    }
                }
                AnimatedVisibility(!keyboard) { LoginFooter(Modifier.onSizeChanged { foot = with(d) { it.height.toDp() } }.staggerIn(7, 90)) }
            }
        }
        // Srila Prabhupada with his books sits on the golden curve, as large as the room between the card and his words allows.
        val room by animateDpAsState(full - heroHeight - middle - foot, label = "room")
        if (!keyboard && room >= 70.dp) Image(
            painterResource(R.drawable.login_prabhupada_books), "Srila Prabhupada with his books",
            Modifier.align(Alignment.BottomCenter).padding(bottom = foot - 10.dp).height(minOf(room, 240.dp)).staggerIn(8, 90),
            contentScale = ContentScale.Fit
        )
    }
}

/** The upper part of the temple, melting into the page, with Sri Sri Radha Govinda in a golden circle on the right. */
@Composable
private fun LoginHero(height: Dp) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val pop by animateFloatAsState(if (shown) 1f else 0.85f, spring(dampingRatio = 0.6f, stiffness = 140f), label = "hero")
    val glow by rememberInfiniteTransition(label = "glow").animateFloat(
        0.35f, 0.8f, infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "g"
    )
    BoxWithConstraints(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.BottomCenter) {
        Image(painterResource(R.drawable.login_temple), "ISKCON Tirupati temple", Modifier.matchParentSize().padding(bottom = 2.dp), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to PlumDeep.copy(alpha = 0.55f), 0.16f to Color.Transparent, 0.6f to Color.Transparent, 1f to Plum)))
        // On the right, beside the gopuram.
        val photo = minOf(height * 0.52f, maxWidth * 0.3f, 170.dp)
        Box(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 6.dp).widthIn(max = 620.dp).fillMaxWidth().padding(horizontal = 14.dp), contentAlignment = Alignment.TopEnd) {
            Box(
                Modifier.size(photo)
                    .graphicsLayer { scaleX = pop; scaleY = pop; alpha = ((pop - 0.85f) / 0.15f).coerceIn(0f, 1f) }
                    .drawBehind {
                        drawCircle(Brush.radialGradient(listOf(TitleGold.copy(alpha = glow * 0.6f), Color.Transparent), radius = size.width * 0.75f), radius = size.width * 0.75f)
                    }
                    .clip(CircleShape).background(RoyalGold).padding(2.5.dp).clip(CircleShape)
            ) { Image(painterResource(R.drawable.login_govinda), "Sri Sri Radha Govinda", Modifier.matchParentSize(), contentScale = ContentScale.Crop, alignment = BiasAlignment(0.2f, 0f)) }
        }
    }
}

@Composable
private fun LoginTitle(emblem: Boolean) {
    Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (emblem) Emblem(Modifier.padding(top = 6.dp).size(190.dp, 36.dp).staggerIn(1, 90))
        // Sizes in dp, so a large system font does not break the title into two lines.
        val d = LocalDensity.current
        Text("ISKCON TIRUPATI", color = Color.White, fontFamily = Cormorant, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
            fontSize = with(d) { 34.dp.toSp() }, lineHeight = with(d) { 36.dp.toSp() }, letterSpacing = 1.sp, modifier = Modifier.staggerIn(2, 90))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.staggerIn(3, 90)) {
            Box(Modifier.width(40.dp).height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, TitleGold))))
            Text("Book Distribution App", color = TitleGold, fontFamily = Cormorant, fontWeight = FontWeight.Medium, fontStyle = FontStyle.Italic, maxLines = 1, softWrap = false,
                fontSize = with(d) { 24.dp.toSp() }, lineHeight = with(d) { 28.dp.toSp() })
            Box(Modifier.width(40.dp).height(1.dp).background(Brush.horizontalGradient(listOf(TitleGold, Color.Transparent))))
        }
    }
}

/** The BBT emblem between two golden curved lines. */
@Composable
private fun Emblem(modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            for (dir in listOf(-1f, 1f)) {
                val line = Path().apply {
                    moveTo(center.x + dir * 26.dp.toPx(), size.height * 0.62f)
                    quadraticTo(center.x + dir * size.width * 0.32f, size.height * 0.4f, center.x + dir * size.width / 2, size.height * 0.62f)
                }
                drawPath(line, TitleGold, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        BbtEmblem(Modifier.size(36.dp))
    }
}

/** The sky of the temple photo again at the foot of the page, fading upwards into the plum as the sky at the top fades downwards. */
@Composable
private fun LoginSky(modifier: Modifier) {
    Image(
        painterResource(R.drawable.login_sky), null,
        // Faded by its own transparency, so there is no line where it begins, whatever the page colour is there.
        modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color.Black.copy(alpha = 0.2f), 1f to Color.Black.copy(alpha = 0.85f)), blendMode = BlendMode.DstIn)
        },
        contentScale = ContentScale.Crop
    )
}

/** Srila Prabhupada's words on a cream and gold band with a golden curve on top, then the copyright and the links. */
@Composable
private fun LoginFooter(modifier: Modifier) {
    val d = LocalDensity.current
    Column(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(CurveRise)) {
            val line = 1.5.dp.toPx()
            val curve = Path().apply { moveTo(0f, size.height); quadraticTo(size.width / 2, 2 * line - size.height, size.width, size.height) }
            drawPath(Path().apply { addPath(curve); lineTo(size.width, size.height + 2f); lineTo(0f, size.height + 2f); close() }, CreamTop)
            drawPath(curve, Gold, style = Stroke(2 * line))
        }
        Column(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(CreamTop, Color(0xFFF3C983)))).padding(horizontal = 20.dp).padding(bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("“Distribution of books and magazines\nis our most important activity.”", color = Plum, fontFamily = Cormorant, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic,
                fontSize = with(d) { 21.dp.toSp() }, lineHeight = with(d) { 23.dp.toSp() }, textAlign = TextAlign.Center)
            Text("Srila Prabhupada, letter of 26 December 1971", color = Plum, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 3.dp))
        }
        Row(Modifier.fillMaxWidth().background(PlumDeep).navigationBarsPadding().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            val uri = LocalUriHandler.current
            val small = MaterialTheme.typography.labelMedium
            val tight = PaddingValues(horizontal = 8.dp)
            Text("© ISKCON Tirupati 2026", color = Color.White.copy(alpha = 0.85f), style = small, maxLines = 1, modifier = Modifier.padding(end = 2.dp))
            Text("·", color = TitleGold)
            TextButton(modifier = Modifier.height(36.dp), contentPadding = tight, onClick = { runCatching { uri.openUri("$LIVE_WEB_BASE/privacy") } }) { Text("Privacy policy", color = Color.White, style = small, maxLines = 1) }
            Text("·", color = TitleGold)
            TextButton(modifier = Modifier.height(36.dp), contentPadding = tight, onClick = { runCatching { uri.openUri("$LIVE_WEB_BASE/terms") } }) { Text("Terms", color = Color.White, style = small, maxLines = 1) }
        }
    }
}

/** Mobile number | Username, with a navy pill that slides to the chosen side. */
@Composable
private fun LoginToggle(selected: Int, onSelect: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(46.dp).shadow(3.dp, CircleShape).background(Color.White, CircleShape).padding(3.dp)) {
        val slot = maxWidth / 2
        val x by animateDpAsState(slot * selected, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow), label = "wayX")
        Box(Modifier.offset(x = x).width(slot).fillMaxHeight().background(Brush.verticalGradient(listOf(Color(0xFF123A6B), Color(0xFF0B2A4D))), CircleShape))
        Row(Modifier.fillMaxSize()) {
            listOf("Mobile number" to Icons.Filled.Phone, "Username" to Icons.Filled.Person).forEachIndexed { i, (label, icon) ->
                val on = i == selected
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape).selectable(on, role = Role.Tab) { onSelect(i) },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, null, Modifier.size(18.dp), tint = if (on) TitleGold else Navy)
                    Spacer(Modifier.width(6.dp))
                    Text(label, color = if (on) Color.White else Navy, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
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
    Spacer(Modifier.height(12.dp))
    Row(
        Modifier.bouncyClick(enabled = enabled && !busy, onClick = onClick).fillMaxWidth().height(50.dp)
            .shadow(if (enabled) 6.dp else 0.dp, CircleShape)
            .clip(CircleShape)
            // Before the fields are filled the button is paler, but still clearly the Login button.
            .background(Brush.horizontalGradient(if (enabled) listOf(Color(0xFFF58A07), Color(0xFFD23C00)) else listOf(Color(0xFFE9B27C), Color(0xFFDB9070))))
            .then(if (enabled) Modifier.shine(periodMs = 4200, alpha = 0.18f) else Modifier)
            .border(1.5.dp, Color.White, CircleShape),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
        else {
            Text(text, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color.White)
        }
    }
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
            username, { username = it }, placeholder = { Text("Username") }, leadingIcon = { Icon(Icons.Outlined.Person, null, tint = Plum) }, shape = RoundedCornerShape(14.dp), singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            password, { password = it }, placeholder = { Text("Password") }, leadingIcon = { Icon(Icons.Outlined.Lock, null, tint = Plum) }, shape = RoundedCornerShape(14.dp), singleLine = true,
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
    var wait by remember { mutableIntStateOf(0) } // seconds until the code can be sent again
    var left by remember { mutableIntStateOf(0) } // seconds the code still works
    var rules by remember { mutableStateOf(30 to 300) } // both of these from the server
    LaunchedEffect(sentAt) {
        if (sentAt == 0L) return@LaunchedEffect
        do {
            val passed = ((System.currentTimeMillis() - sentAt) / 1000).toInt()
            wait = (rules.first - passed).coerceAtLeast(0)
            left = (rules.second - passed).coerceAtLeast(0)
            delay(1000)
        } while (left > 0)
    }

    fun send() = run {
        arrived = ""
        OtpInbox.expect(context) // before the message is sent, or WhatsApp offers only "Copy code"
        val asked = System.currentTimeMillis()
        val r = JSONObject(request("/auth/otp/send", body = JSONObject().put("mobile", mobile)))
        rules = r.optInt("resendAfterS", 30) to r.optInt("expiresInMin", 5) * 60
        wait = rules.first
        left = rules.second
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
        for (n in 1..6) { code = c.take(n); delay(120) }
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
                    label = { Text("WhatsApp number") }, leadingIcon = { Icon(Icons.Outlined.Phone, null, tint = Plum) }, shape = RoundedCornerShape(14.dp), prefix = { Text("+91  ") }, singleLine = true,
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
                CodeStatus(
                    when {
                        done -> "Code is right"
                        arrived.isNotEmpty() -> "Code received, filling it in…"
                        session.busy -> if (code.length == 6) "Checking the code…" else "Sending a new code…"
                        left == 0 -> "This code has expired. Send a new one"
                        code.isNotEmpty() -> ""
                        wait > 0 -> "Waiting for the WhatsApp code…"
                        else -> "No message yet? Type the code or send again"
                    },
                    spinning = !done && (arrived.isNotEmpty() || session.busy || (left > 0 && code.isEmpty() && wait > 0))
                )
                LoginButton(if (done) "Welcome" else "Login", session.busy && !done, code.length == 6 && (left > 0 || done)) { if (!done && !session.busy) verify(code) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = wait == 0 && !session.busy && !done, onClick = { send() }) { Text(if (wait > 0) "Send again in $wait s" else "Send again") }
                    if (left > 0 && !done) Text("·  Valid for ${left / 60}:${(left % 60).toString().padStart(2, '0')}", color = Muted2, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** One line under the boxes that says what is happening, with a small spinner while the person only has to wait. */
@Composable
private fun CodeStatus(text: String, spinning: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 22.dp).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        if (spinning) {
            CircularProgressIndicator(Modifier.size(16.dp), color = Saffron, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = Plum, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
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
