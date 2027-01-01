package com.iskcon.bbt.ui.screens.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Covers already downloaded this session, by cover id (small: a few dozen thumbnails at most are on screen). */
private val coverCache = mutableStateMapOf<String, ImageBitmap>()

/**
 * The cover photo for [coverId], downloaded once and kept on the phone; null while loading or when there is none.
 * [small] = for the Sell tiles, where many are on screen at once.
 */
@Composable
internal fun rememberCover(coverId: String?, token: String, small: Boolean = false): ImageBitmap? {
    val id = coverId?.takeIf { it.isNotBlank() && it != "null" } ?: return null
    val key = if (small) "$id.s" else id
    val context = LocalContext.current
    LaunchedEffect(key) {
        if (coverCache[key] != null) return@LaunchedEffect
        runCatching {
            val file = java.io.File(java.io.File(context.cacheDir, "covers"), "$id.jpg")
            val bytes = withContext(Dispatchers.IO) { if (file.exists()) file.readBytes() else null }
                ?: requestBytes("/books/cover/$id", token).also { b -> withContext(Dispatchers.IO) { runCatching { file.parentFile?.mkdirs(); file.writeBytes(b) } } }
            withContext(Dispatchers.Default) { decodeSampled(bytes, if (small) 260 else 900)?.asImageBitmap() } ?: run { file.delete(); null }
        }.getOrNull()?.let { coverCache[key] = it }
    }
    return coverCache[key]
}

/** Puts a freshly chosen picture in the cache under its new id, so the page shows it without downloading it again. */
internal fun cacheCover(coverId: String, bitmap: Bitmap) { coverCache[coverId] = bitmap.asImageBitmap() }

private fun decodeSampled(bytes: ByteArray, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** Gallery picture → bitmap no larger than [maxSide], upright (ImageDecoder applies EXIF rotation on Android 9+). */
internal fun decodeUri(context: Context, uri: Uri, maxSide: Int = 1200): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val s = info.size
            val scale = maxSide.toFloat() / maxOf(s.width, s.height)
            if (scale < 1f) decoder.setTargetSize((s.width * scale).toInt(), (s.height * scale).toInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { decodeSampled(it, maxSide) }
    }
}.getOrNull()

/** JPEG, under the server's 1.5 MB limit, as base64. */
internal fun coverToBase64(b: Bitmap): String {
    val scaled = run {
        val side = maxOf(b.width, b.height)
        if (side <= 1200) b else Bitmap.createScaledBitmap(b, b.width * 1200 / side, b.height * 1200 / side, true)
    }
    var q = 85
    var bytes: ByteArray
    do {
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, q, out)
        bytes = out.toByteArray()
        q -= 10
    } while (bytes.size > 1_200_000 && q > 30)
    return Base64.encodeToString(bytes, Base64.NO_WRAP)
}

/** Short tag for a language, for the badge in the search bar. */
internal fun languageShort(language: String?): String {
    val l = language?.trim().orEmpty()
    if (l.isEmpty()) return "ALL"
    return when (l.lowercase()) {
        "english" -> "EN"; "telugu" -> "TE"; "hindi" -> "HI"; "tamil" -> "TA"; "kannada" -> "KN"; "malayalam" -> "ML"
        "marathi" -> "MR"; "bengali", "bangla" -> "BN"; "gujarati" -> "GU"; "odia", "oriya" -> "OR"; "sanskrit" -> "SA"
        "punjabi" -> "PA"; "urdu" -> "UR"; "assamese" -> "AS"; "nepali" -> "NE"
        else -> l.take(3).uppercase()
    }
}

private val coverPalette = listOf(
    Color(0xFF13294B) to Color(0xFF2B4C80), Color(0xFF6B1E2A) to Color(0xFF9A3442), Color(0xFF7A4A0E) to Color(0xFFB0741F),
    Color(0xFF1E4D3A) to Color(0xFF2F7556), Color(0xFF4A2463) to Color(0xFF6E3B8F), Color(0xFF8A3B12) to Color(0xFFC0612A)
)

/**
 * A book cover: the photo when there is one, otherwise a cloth-bound cover with initials, title and language.
 * [badge] draws a small gold camera disc (tap-to-change hint) in the corner.
 */
@Composable
internal fun BookCover(title: String, language: String, height: Dp, dimmed: Boolean, image: ImageBitmap?, badge: Boolean = false, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp, topStart = 3.dp, bottomStart = 3.dp)
    Box(modifier.size(width = height * 0.72f, height = height)) {
        Box(Modifier.fillMaxSize().clip(shape)) {
            if (image != null) {
                Image(image, contentDescription = "Cover of $title", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (dimmed) 0.55f else 1f })
                Box(Modifier.align(Alignment.CenterStart).width(5.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.18f)))
                Box(Modifier.fillMaxSize().border(1.dp, Gold.copy(alpha = 0.8f), shape))
            } else {
                val (dark, light) = if (dimmed) Color(0xFF8D8D8D) to Color(0xFFB5B5B5) else coverPalette[(title.hashCode() and 0x7fffffff) % coverPalette.size]
                val initials = title.split(' ', '-').filter { it.isNotBlank() && it.first().isLetter() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "B" }
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(light, dark))))
                Box(Modifier.align(Alignment.CenterStart).width(6.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.25f)))
                Box(Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp).fillMaxSize().border(1.dp, Gold.copy(alpha = if (dimmed) 0.3f else 0.9f), RoundedCornerShape(4.dp)))
                Column(
                    Modifier.fillMaxSize().padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(initials, color = GoldSoft, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    Text(title.ifBlank { "New book" }, color = Color.White, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Serif, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Text(language.uppercase(), color = GoldSoft, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
        if (badge) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(4.dp).size(30.dp).clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(Color(0xFFFFD976), Color(0xFFE09A1F))))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.CameraAlt, contentDescription = "Change cover", tint = NavyDeep, modifier = Modifier.size(16.dp)) }
        }
    }
}

/** List thumbnail: the cover photo if the book has one, else the generated tile. */
@Composable
internal fun BookThumb(book: org.json.JSONObject, token: String, size: Dp) {
    val image = rememberCover(book.optString("cover_id"), token)
    val dimmed = !book.optBoolean("active", true)
    if (image != null) BookCover(book.optString("title"), book.optString("language"), size, dimmed, image)
    else BookTile(book.optString("title"), book.optString("language"), size, dimmed = dimmed)
}

/** Camera and gallery launchers for a cover. Keep it on the page (not inside the dialog) so results arrive after the dialog closes. */
internal class CoverPicker(val takePhoto: () -> Unit, val chooseFromGallery: () -> Unit)

@Composable
internal fun rememberCoverPicker(onPicked: (Bitmap) -> Unit, onError: (String) -> Unit): CoverPicker {
    val context = LocalContext.current
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) decodeUri(context, uri)?.let(onPicked) ?: onError("Could not open that picture")
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp -> if (bmp != null) onPicked(bmp) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) camera.launch(null) else onError("Camera permission is needed to photograph the cover")
    }
    return remember(gallery, camera, permission) {
        CoverPicker(
            takePhoto = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) camera.launch(null)
                else permission.launch(Manifest.permission.CAMERA)
            },
            chooseFromGallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        )
    }
}

/** Royal sheet: take a photo, choose from the gallery, or (when there is one) remove the cover. */
@Composable
internal fun CoverPickerDialog(hasCover: Boolean, picker: CoverPicker, onDismiss: () -> Unit, onRemove: () -> Unit) {
    val pop = remember { Animatable(0.85f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(26.dp), color = Ivory, border = BorderStroke(1.dp, Gold.copy(alpha = 0.6f)), shadowElevation = 16.dp,
            modifier = Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = ((pop.value - 0.85f) / 0.15f).coerceIn(0f, 1f) }
        ) {
            Column {
                Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(NavyDeep, Navy)))) {
                    RotatingMandala(Modifier.size(140.dp).align(Alignment.CenterEnd).padding(start = 30.dp), alpha = 0.12f)
                    Column(Modifier.padding(20.dp)) {
                        Text("BOOK COVER", color = GoldSoft, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text(if (hasCover) "Change the cover" else "Add a cover", color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    }
                }
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CoverOption(Icons.Filled.CameraAlt, "Take a photo", "Photograph the front cover", Navy) { onDismiss(); picker.takePhoto() }
                    CoverOption(Icons.Filled.PhotoLibrary, "Choose from gallery", "A picture saved on this phone", Navy) { onDismiss(); picker.chooseFromGallery() }
                    if (hasCover) CoverOption(Icons.Filled.Delete, "Remove cover", "Go back to the plain cover", Danger) { onDismiss(); onRemove() }
                }
            }
        }
    }
}

@Composable
internal fun CoverOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, color: Color, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = Color.White, border = BorderStroke(0.8.dp, GoldSoft), modifier = Modifier.fillMaxWidth().bouncyClick(onClick = onClick)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = color)
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text(title, color = color, fontWeight = FontWeight.SemiBold)
                Text(sub, color = Muted2, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
