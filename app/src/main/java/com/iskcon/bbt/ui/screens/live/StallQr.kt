package com.iskcon.bbt.ui.screens.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

// The stall's own UPI QR: a picture the admin puts up under Stalls, shown to the customer for an Offline payment.

private val qrPictures = mutableStateMapOf<String, ImageBitmap>()

internal fun JSONObject.imageId(): String? = optString("image_id").takeIf { it.isNotBlank() && it != "null" }

/** The stall's QR record that has a picture, or null. */
internal fun stallQr(session: LiveSession, stallId: String): JSONObject? =
    session.qrs.firstOrNull { it.optString("location_id") == stallId && it.optString("purpose") == "books" && it.imageId() != null }

/** The picture, kept on the phone after the first download: Offline payment must work without network. */
@Composable
internal fun rememberStallQr(session: LiveSession, stallId: String): ImageBitmap? {
    val id = stallQr(session, stallId)?.imageId() ?: return null
    val context = LocalContext.current
    LaunchedEffect(id, session.offline) {
        if (qrPictures[id] != null) return@LaunchedEffect
        val file = File(File(context.filesDir, "stall-qr").apply { mkdirs() }, "$id.jpg")
        val bmp = runCatching {
            withContext(Dispatchers.IO) { if (file.exists()) BitmapFactory.decodeFile(file.path) else null } ?: run {
                val bytes = requestBytes("/locations/qr/$id", session.token)
                withContext(Dispatchers.IO) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { file.writeBytes(bytes) } }
            }
        }.getOrNull()
        if (bmp != null) qrPictures[id] = bmp.asImageBitmap()
    }
    return qrPictures[id]
}

/** Offline payment: the stall's own QR and the amount. The seller sees the money arrive, then presses Received. */
@Composable
internal fun OfflineQrScreen(session: LiveSession, cashPaise: Long, onBack: () -> Unit, onCancelOrder: () -> Unit, onReceived: (qrId: String) -> Unit) {
    val qr = stallQr(session, session.stallId)
    val picture = rememberStallQr(session, session.stallId)
    var cancelling by remember { mutableStateOf(false) }
    val amount = session.cartEstimatePaise - cashPaise
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Ask the customer to pay", style = MaterialTheme.typography.titleMedium, color = Navy)
        Text(formatRupees(amount), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = Navy)
        if (cashPaise > 0) Text("and take ${formatRupees(cashPaise)} in cash (total ${formatRupees(session.cartEstimatePaise)})", color = Navy, fontWeight = FontWeight.SemiBold)
        Surface(shape = RoundedCornerShape(16.dp), color = Color.White, border = BorderStroke(1.dp, GoldSoft), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth(0.86f)) {
            Box(Modifier.padding(10.dp).heightIn(min = 160.dp, max = 330.dp), contentAlignment = Alignment.Center) {
                if (picture != null) Image(picture, contentDescription = "Stall UPI QR code", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
                else Text(if (qr == null) "This stall has no QR picture yet. The admin can add it under Stalls." else if (session.offline) "The QR picture is not on this phone yet. Connect to the internet once." else "Loading the QR…",
                    color = Danger, textAlign = TextAlign.Center)
            }
        }
        Text("The customer scans it and types ${formatRupees(amount)}. Press Received only after you see the payment.", color = Muted2, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        Button(
            enabled = qr != null && picture != null && !session.busy && session.canRecordSale, onClick = { qr?.let { onReceived(it.optString("id")) } },
            colors = ButtonDefaults.buttonColors(containerColor = Success), modifier = Modifier.fillMaxWidth().height(56.dp)
        ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null)
            Text("  Received ${formatRupees(amount)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(enabled = !session.busy, onClick = onBack, modifier = Modifier.weight(1f).height(50.dp)) { Text("Back to books", color = Navy) }
            TextButton(enabled = !session.busy, onClick = { cancelling = true }, modifier = Modifier.weight(1f).height(50.dp)) { Text("Cancel order", color = Danger) }
        }
    }
    if (cancelling) RoyalDialog("Cancel order", "Cancel this order?", { cancelling = false }, "Cancel order", onConfirm = { cancelling = false; onCancelOrder() }, dismiss = "Keep it") {
        Text("The cart is emptied and nothing is sold. If the customer has already paid, press Received instead.", color = Muted2)
    }
}

// ------------------------------------------------------------------ admin: put the picture up

/** Text inside the QR of [b], or null when none can be read. */
private fun readQr(b: Bitmap): String? {
    for (side in listOf(maxOf(b.width, b.height), 800, 500)) {
        val k = side.toFloat() / maxOf(b.width, b.height)
        val s = if (k >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true)
        val px = IntArray(s.width * s.height).also { s.getPixels(it, 0, s.width, 0, 0, s.width, s.height) }
        runCatching { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(s.width, s.height, px))), mapOf(DecodeHintType.TRY_HARDER to true)).text }
            .getOrNull()?.let { return it }
    }
    return null
}

/** A downloaded QR is often a see-through PNG; a JPEG would turn that black. */
private fun onWhite(b: Bitmap): Bitmap = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also {
    android.graphics.Canvas(it).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(b, 0f, 0f, null) }
}

private fun pick(context: Context, uri: android.net.Uri): Bitmap? = decodeUri(context, uri, 1200)?.let(::onWhite)

/** On a stall's card: its QR picture, with Add, Change and Remove. */
@Composable
internal fun StallQrBlock(session: LiveSession, loc: JSONObject, run: (suspend () -> Unit) -> Unit, refreshAll: suspend () -> Unit) {
    val context = LocalContext.current
    val id = loc.optString("id")
    val name = placeTitle(loc)
    val has = stallQr(session, id) != null
    val picture = rememberStallQr(session, id)
    var chosen by remember { mutableStateOf<Bitmap?>(null) }
    var viewing by remember { mutableStateOf(false) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { chosen = pick(context, uri); if (chosen == null) session.message = "Could not open that picture" }
    }
    fun choose() { viewing = false; gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    fun save(b: Bitmap?) = run {
        val body = JSONObject().put("requestId", newRequestId()).put("locationId", id)
        body.put("photo", if (b == null) JSONObject.NULL else withContext(Dispatchers.Default) { coverToBase64(b) })
        request("/locations/qr", session.token, body)
        chosen = null; viewing = false
        refreshAll()
        session.message = if (b == null) "QR taken off $name" else "QR saved for $name"
    }
    Surface(shape = RoundedCornerShape(12.dp), color = Color.White, border = BorderStroke(0.8.dp, GoldSoft), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                if (picture != null) Image(picture, contentDescription = "QR of $name", modifier = Modifier.size(52.dp).bouncyClick { viewing = true })
                else Icon(Icons.Filled.QrCode2, contentDescription = null, tint = if (has) Navy else Muted2, modifier = Modifier.size(34.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text("QR for Offline payment", color = Navy, fontWeight = FontWeight.SemiBold)
                Muted(if (has) "Shown to customers at this stall" else "No QR picture yet")
            }
            IconPill(Icons.Filled.QrCode2, if (has) "View" else "Upload", enabled = !session.busy) { if (has) viewing = true else choose() }
        }
    }
    if (viewing) RoyalDialog("Offline payment QR", name, { viewing = false }, "Change QR", confirmEnabled = !session.busy, onConfirm = { choose() }, dismiss = "Close") {
        if (picture != null) Image(picture, contentDescription = "QR of $name", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp)) else Muted("Loading the QR…")
        TextButton(enabled = !session.busy, onClick = { save(null) }) { Text("Remove this QR", color = Danger) }
    }
    chosen?.let { b ->
        val text by androidx.compose.runtime.produceState<String?>(null, b) { value = withContext(Dispatchers.Default) { readQr(b).orEmpty() } }
        RoyalDialog("Offline payment QR", name, { chosen = null }, "Save QR", confirmEnabled = !session.busy && text != null, onConfirm = { save(b) }, dismiss = "Cancel") {
            Image(b.asImageBitmap(), contentDescription = "Chosen QR", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp))
            val t = text
            when {
                t == null -> Muted("Reading the QR…")
                t.startsWith("upi://", ignoreCase = true) -> {
                    val u = runCatching { android.net.Uri.parse(t) }.getOrNull()
                    Text("Money will go to ${listOfNotNull(u?.getQueryParameter("pn"), u?.getQueryParameter("pa")).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "this UPI account" }}", color = Success, fontWeight = FontWeight.SemiBold)
                    Muted("Check that this is the right account for $name.")
                }
                t.isEmpty() -> Text("The app cannot read a QR in this picture. Choose a clearer one, or test it with a UPI app before using it.", color = Danger)
                else -> Text("This QR is not a UPI payment QR. Please check it.", color = Danger)
            }
            if (session.message.isNotEmpty()) Text(session.message, color = Danger, style = MaterialTheme.typography.bodySmall)
        }
    }
}
