package com.iskcon.bbt.ui.screens.live

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Saffron
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONObject

/** What happened to the last scanned code (filled by the Sell tab, shown on the scan screen). */
data class ScanResult(val good: Boolean, val text: String, val row: JSONObject?, val at: Long = SystemClock.elapsedRealtime())

/**
 * Full-screen camera scanner: gold corner brackets, moving scan line, torch. Scans continuously; each new code is
 * handed to [onCode] (the Sell tab adds it to the cart) and the result card shows what was added.
 */
@Composable
fun ScanScreen(result: ScanResult?, cartBooks: Int, cartTotal: String, offerLeft: String? = null, onCode: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; asked = true }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    BackHandler(onBack = onClose)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) CameraPreview(onCamera = { camera = it }, onCode = onCode)
        else Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Camera permission is needed to scan books.", color = Color.White)
            if (asked) OutlinedButton(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Allow camera", color = GoldSoft) }
        }
        ScanOverlay(Modifier.fillMaxSize())

        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(NavyDeep, Navy.copy(alpha = 0.85f)))).statusBarsPadding().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) }
            Text(if (offerLeft != null) "Scan offer item" else "Scan Book", color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, modifier = Modifier.weight(1f))
            IconButton(enabled = camera?.cameraInfo?.hasFlashUnit() == true, onClick = {
                torch = !torch
                camera?.cameraControl?.enableTorch(torch)
            }) { Icon(if (torch) Icons.Filled.FlashOn else Icons.Filled.FlashOff, contentDescription = "Torch", tint = if (torch) Gold else Color.White) }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AnimatedVisibility(visible = result != null, enter = slideInVertically { it / 2 } + fadeIn(), exit = fadeOut()) {
                result?.let { r -> ScanResultCard(r, if (offerLeft != null) "Free item added" else "Book added") }
            }
            if (result == null) Surface(color = Color.Black.copy(alpha = 0.55f), shape = RoundedCornerShape(50)) {
                Text("Point the camera at the book's barcode", color = Color.White, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
            }
            SaffronButton(
                text = if (offerLeft != null) "Done • $offerLeft left in offers" else if (cartBooks > 0) "Review cart • $cartBooks ${if (cartBooks == 1) "book" else "books"} • $cartTotal" else "Done",
                enabled = true, onClick = onClose, icon = Icons.Filled.CheckCircle
            )
        }
    }
}

@Composable
private fun ScanResultCard(r: ScanResult, added: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(50)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (r.good) Icons.Filled.CheckCircle else Icons.Filled.Error, contentDescription = null, tint = if (r.good) Success else Danger)
                Text(if (r.good) "  $added" else "  " + r.text, color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }
        val row = r.row ?: return@Column
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFFBF3)), border = BorderStroke(0.8.dp, GoldSoft)) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BookTile(row.optString("title"), row.optString("language"), size = 72.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(row.optString("title"), style = MaterialTheme.typography.titleMedium, color = Navy, maxLines = 2)
                    LanguagePill(row.optString("language"))
                    Text(formatRupees(effectivePricePaise(row)), style = MaterialTheme.typography.headlineSmall, color = Navy)
                }
                val stock = row.optInt("quantity")
                Text("Stock: $stock", color = if (stock > 0) Success else Danger, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Small parchment pill with the book's language. */
@Composable
fun LanguagePill(language: String) {
    if (language.isBlank() || language == "null") return
    Surface(color = Color(0xFFF1E6D2), shape = RoundedCornerShape(6.dp)) {
        Text(language, style = MaterialTheme.typography.labelMedium, color = Navy, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

/** Dims everything outside the scan window, then draws gold corner brackets and a sweeping saffron line. */
@Composable
internal fun ScanOverlay(modifier: Modifier) {
    val sweep by rememberInfiniteTransition(label = "scan").animateFloat(
        0.08f, 0.92f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Reverse), label = "line"
    )
    Canvas(modifier) {
        val boxW = size.width * 0.78f
        val boxH = boxW * 0.72f
        val left = (size.width - boxW) / 2
        val top = size.height * 0.36f - boxH / 2
        val window = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(left, top, left + boxW, top + boxH, CornerRadius(24f))) }
        clipPath(window, clipOp = ClipOp.Difference) { drawRect(Color.Black.copy(alpha = 0.5f)) }

        val arm = boxW * 0.16f
        val stroke = Stroke(width = 10f, cap = StrokeCap.Round)
        fun corner(x: Float, y: Float, dx: Float, dy: Float) {
            drawPath(Path().apply { moveTo(x, y + dy * arm); lineTo(x, y); lineTo(x + dx * arm, y) }, Color.White, style = stroke)
            drawPath(Path().apply { moveTo(x, y + dy * arm); lineTo(x, y); lineTo(x + dx * arm, y) }, Gold.copy(alpha = 0.6f), style = Stroke(4f, cap = StrokeCap.Round))
        }
        corner(left, top, 1f, 1f); corner(left + boxW, top, -1f, 1f)
        corner(left, top + boxH, 1f, -1f); corner(left + boxW, top + boxH, -1f, -1f)

        val y = top + boxH * sweep
        drawRect(
            Brush.verticalGradient(listOf(Color.Transparent, Saffron.copy(alpha = 0.35f), Color.Transparent), startY = y - 24f, endY = y + 24f),
            topLeft = Offset(left + 12f, y - 24f), size = Size(boxW - 24f, 48f)
        )
        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, Saffron, Gold, Saffron, Color.Transparent), startX = left, endX = left + boxW),
            Offset(left + 8f, y), Offset(left + boxW - 8f, y), strokeWidth = 4f)
    }
}

@Composable
internal fun CameraPreview(onCamera: (Camera) -> Unit, onCode: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onCode)
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(
                Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_CODE_93, Barcode.FORMAT_ITF, Barcode.FORMAT_QR_CODE
            ).build()
        )
    }
    // Same code is ignored for 2.5 s so one book held in view isn't added again and again.
    val gate = remember { object { var last = ""; var lastAt = 0L } }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) { onDispose { provider?.unbindAll(); scanner.close() } }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val view = PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(ContextCompat.getMainExecutor(ctx), BarcodeAnalyzer(scanner) { code ->
                    val now = SystemClock.elapsedRealtime()
                    if (code == gate.last && now - gate.lastAt < 2500) return@BarcodeAnalyzer
                    if (now - gate.lastAt < 900) return@BarcodeAnalyzer
                    gate.last = code; gate.lastAt = now
                    latest(code)
                })
                runCatching {
                    p.unbindAll()
                    onCamera(p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis))
                }
            }, ContextCompat.getMainExecutor(context))
            view
        }
    )
}

private class BarcodeAnalyzer(
    private val scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    private val onCode: (String) -> Unit
) : ImageAnalysis.Analyzer {
    @OptIn(ExperimentalGetImage::class)
    override fun analyze(proxy: androidx.camera.core.ImageProxy) {
        val media = proxy.image
        if (media == null) { proxy.close(); return }
        scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
            .addOnSuccessListener { list -> list.firstNotNullOfOrNull { it.rawValue?.takeIf(String::isNotBlank) }?.let(onCode) }
            .addOnCompleteListener { proxy.close() }
    }
}
