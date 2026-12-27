package com.iskcon.bbt.ui.screens.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/*
 * Staff documents: photograph, pick or choose a PDF, upload to our server, and look at them inside the app
 * (so an Aadhaar copy is never handed to another app or left on the phone).
 */

internal data class DocKind(val id: String, val label: String, val required: Boolean = false, val many: Boolean = false)

internal val DocKinds = listOf(
    DocKind("photo", "Photo", required = true),
    DocKind("aadhaar", "Aadhaar", required = true),
    DocKind("bank_passbook", "Bank passbook", required = true),
    DocKind("resume", "Resume"),
    DocKind("certificate", "Certificates", many = true),
    DocKind("experience", "Experience letters", many = true),
    DocKind("reference_aadhaar", "Reference's Aadhaar", many = true),
    DocKind("other", "Other papers", many = true)
)

/** Everything except the photo, which is changed by tapping the round picture. */
internal val PaperKinds = DocKinds.filter { it.id != "photo" }

/** A picked file, ready to upload. */
internal class DocFile(val bytes: ByteArray, val name: String)

/** One file in the list: on the server ([id]) or still waiting for "Create staff" ([file]). */
internal class DocItem(val kind: String, val name: String, val id: String? = null, val file: DocFile? = null)

internal const val STAFF_DOCS = "/staff/documents/"
private const val MAX_BYTES = 2_000_000

private fun docsDir(context: Context) = File(context.cacheDir, "docs").apply { mkdirs() }

private fun toJpeg(b: Bitmap): ByteArray {
    var q = 88
    var bytes: ByteArray
    do {
        bytes = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()
        q -= 12
    } while (bytes.size > 1_400_000 && q > 30)
    return bytes
}

/** Pages of a PDF as pictures (first 5). Throws a clear message for a PDF with a password. */
private fun renderPdf(context: Context, bytes: ByteArray, maxPages: Int = 5): List<Bitmap> {
    val tmp = File.createTempFile("view", ".pdf", docsDir(context))
    return try {
        tmp.writeBytes(bytes)
        ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { pdf ->
                (0 until minOf(pdf.pageCount, maxPages)).map { i ->
                    pdf.openPage(i).use { page ->
                        val w = 1080
                        val h = (w.toFloat() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 3000)
                        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                            it.eraseColor(android.graphics.Color.WHITE)
                            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
        }
    } catch (e: SecurityException) {
        throw IllegalStateException("This PDF has a password. Take a photo of the paper instead")
    } catch (e: java.io.IOException) {
        throw IllegalStateException("This PDF could not be opened")
    } finally {
        tmp.delete()
    }
}

private fun readDoc(context: Context, uri: Uri): DocFile {
    val name = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull().orEmpty().takeLast(100)
    val head = ByteArray(5)
    val n = context.contentResolver.openInputStream(uri)?.use { it.read(head) } ?: throw IllegalStateException("Could not open that file")
    if (n == 5 && String(head, Charsets.ISO_8859_1) == "%PDF-") {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (out.size() <= MAX_BYTES) { val r = input.read(buf); if (r < 0) break; out.write(buf, 0, r) }
            out.toByteArray()
        } ?: throw IllegalStateException("Could not open that file")
        if (bytes.size > MAX_BYTES) throw IllegalStateException("The PDF is larger than 2 MB. Take a photo of the paper instead")
        renderPdf(context, bytes, 1).forEach { it.recycle() } // checks it opens, so the admin can read it later
        return DocFile(bytes, name.ifBlank { "document.pdf" })
    }
    val picture = decodeUri(context, uri, 1800) ?: throw IllegalStateException("Only photos and PDF files can be uploaded")
    return DocFile(toJpeg(picture), name.ifBlank { "photo.jpg" })
}

internal class DocPicker(val camera: () -> Unit, val gallery: () -> Unit, val pdf: () -> Unit)

/** Keep it on the page (not inside a dialog), so the result still arrives after the dialog closes. */
@Composable
internal fun rememberDocPicker(onPicked: (DocFile) -> Unit, onError: (String) -> Unit): DocPicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picked by rememberUpdatedState(onPicked)
    val failed by rememberUpdatedState(onError)
    val shot = remember { File(docsDir(context), "shot.jpg") }
    fun read(uri: Uri, after: () -> Unit = {}) {
        scope.launch {
            try {
                val doc = withContext(Dispatchers.IO) { readDoc(context, uri) }
                picked(doc)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(if (e is IllegalStateException) e.message ?: "Could not open that file" else "Could not open that file")
            } catch (e: OutOfMemoryError) {
                failed("That picture is too large for this phone")
            } finally { after() }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) read(it) }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) read(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) read(Uri.fromFile(shot)) { shot.delete() } else shot.delete()
    }
    fun shoot() {
        runCatching { camera.launch(FileProvider.getUriForFile(context, context.packageName + ".files", shot)) }.onFailure { failed("No camera app found on this phone") }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) shoot() else failed("Allow the camera to photograph the document")
    }
    return DocPicker(
        camera = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) shoot()
            else permission.launch(Manifest.permission.CAMERA)
        },
        gallery = { runCatching { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.onFailure { failed("No gallery found on this phone") } },
        pdf = { runCatching { pdf.launch(arrayOf("application/pdf")) }.onFailure { failed("No file app found on this phone") } }
    )
}

/** Photos of people seen in this session, by path. Kept only in memory and cleared at logout. */
private val staffPhotos = androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.graphics.ImageBitmap>()
internal fun clearStaffPhotos() = staffPhotos.clear()

/** The photo with document id [id]; null while loading or when there is none. */
@Composable
internal fun rememberStaffPhoto(id: String?, token: String, base: String = STAFF_DOCS): androidx.compose.ui.graphics.ImageBitmap? {
    if (id.isNullOrBlank() || id == "null") return null
    LaunchedEffect(id) {
        if (staffPhotos[id] != null) return@LaunchedEffect
        try {
            val bytes = requestBytes(base + id, token)
            withContext(Dispatchers.Default) { smallPhoto(bytes) }?.let { staffPhotos[id] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { } // initials stay
    }
    return staffPhotos[id]
}

private fun smallPhoto(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
    var sample = 1
    while (minOf(o.outWidth, o.outHeight) / (sample * 2) >= 320) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}

/** Round photo that is changed by tapping it. [locked] = a tap only tells why it cannot change. */
@Composable
internal fun PhotoAvatar(
    name: String, size: androidx.compose.ui.unit.Dp, photo: androidx.compose.ui.graphics.ImageBitmap?, enabled: Boolean,
    locked: String? = null, onError: (String) -> Unit, onPicked: (DocFile) -> Unit
) {
    var choosing by remember { mutableStateOf(false) }
    val picker = rememberDocPicker(onPicked = onPicked, onError = onError)
    Box(Modifier.bouncyClick(enabled = enabled) { if (locked != null) onError(locked) else choosing = true }) {
        RingAvatar(name, size, photo)
        if (locked == null) Box(
            Modifier.align(Alignment.BottomEnd).size(26.dp).clip(androidx.compose.foundation.shape.CircleShape).background(RoyalGold), contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.CameraAlt, contentDescription = if (photo == null) "Add photo" else "Change photo", tint = NavyDeep, modifier = Modifier.size(15.dp)) }
    }
    if (choosing) RoyalDialog(kicker = "Photo", title = if (photo == null) "Add a photo" else "Change the photo", onDismiss = { choosing = false }) {
        CoverOption(Icons.Filled.CameraAlt, "Take a photo", "Face in the middle, in good light", Navy) { choosing = false; picker.camera() }
        CoverOption(Icons.Filled.PhotoLibrary, "Choose from gallery", "A picture saved on this phone", Navy) { choosing = false; picker.gallery() }
    }
}

/** A photo that waits for "Create staff". */
@Composable
internal fun rememberPicked(file: DocFile?): androidx.compose.ui.graphics.ImageBitmap? = remember(file) { file?.let { smallPhoto(it.bytes) } }

/** The list of document kinds with their files. [canChange] false = locked: files can only be opened. */
@Composable
internal fun DocumentRows(
    items: List<DocItem>, canChange: Boolean, busy: Boolean, kinds: List<DocKind> = DocKinds,
    onPicked: (DocKind, DocFile) -> Unit, onOpen: (DocItem) -> Unit, onRemove: (DocItem) -> Unit, onError: (String) -> Unit
) {
    var target by remember { mutableStateOf(DocKinds.first()) }
    var choosing by remember { mutableStateOf(false) }
    val picker = rememberDocPicker(onPicked = { onPicked(target, it) }, onError = onError)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        kinds.forEach { kind ->
            val files = items.filter { it.kind == kind.id }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(GoldSoft.copy(alpha = 0.18f)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (files.isNotEmpty()) Icons.Filled.CheckCircle else Icons.Filled.Description, contentDescription = null,
                        tint = if (files.isNotEmpty()) Success else Muted2, modifier = Modifier.size(20.dp)
                    )
                    Row(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(kind.label, color = Navy, fontWeight = FontWeight.SemiBold)
                        if (kind.required) Text(" *", color = Danger, fontWeight = FontWeight.Bold)
                        else Text(" (optional)", color = Muted2, style = MaterialTheme.typography.bodySmall)
                    }
                    if (canChange) IconPill(
                        if (files.isNotEmpty() && !kind.many) Icons.Filled.CameraAlt else Icons.Filled.Add,
                        if (files.isEmpty()) "Upload" else if (kind.many) "Add" else "Change", enabled = !busy
                    ) { target = kind; choosing = true }
                    else if (files.isNotEmpty()) Icon(Icons.Filled.Lock, contentDescription = "Locked", tint = Muted2, modifier = Modifier.size(16.dp))
                }
                files.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            d.name.ifBlank { "Open" }, color = Navy, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).bouncyClick { onOpen(d) }.padding(start = 30.dp, top = 10.dp, bottom = 10.dp)
                        )
                        if (canChange) IconButton(enabled = !busy, onClick = { onRemove(d) }) { Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = Danger, modifier = Modifier.size(18.dp)) }
                    }
                }
            }
        }
        if (kinds.any { it.required }) Text("* Needed before the admin can verify. Photos or PDF, up to 2 MB.", color = Muted2, style = MaterialTheme.typography.bodySmall)
    }
    if (choosing) RoyalDialog(kicker = "Document", title = target.label, onDismiss = { choosing = false }) {
        CoverOption(Icons.Filled.CameraAlt, "Take a photo", "Photograph the paper", Navy) { choosing = false; picker.camera() }
        CoverOption(Icons.Filled.PhotoLibrary, "Choose from gallery", "A picture saved on this phone", Navy) { choosing = false; picker.gallery() }
        if (target.id != "photo") CoverOption(Icons.Filled.PictureAsPdf, "Choose a PDF", "A file saved on this phone", Navy) { choosing = false; picker.pdf() }
    }
}

/** Uploads one document; [staffId] null = my own. */
internal suspend fun uploadDoc(session: LiveSession, staffId: String?, kind: String, doc: DocFile) {
    val b64 = withContext(Dispatchers.Default) { Base64.encodeToString(doc.bytes, Base64.NO_WRAP) }
    val body = JSONObject().put("requestId", newRequestId()).put("kind", kind).put("name", doc.name).put("file", b64)
    if (staffId != null) body.put("staffId", staffId)
    request("/staff/documents", session.token, body)
}

/** Documents that are already on the server: every change is saved at once. */
@Composable
internal fun ServerDocuments(
    session: LiveSession, staffId: String?, profile: JSONObject, run: (suspend () -> Unit) -> Unit, kinds: List<DocKind> = DocKinds, reload: suspend () -> Unit
) {
    val docs = profile.optJSONArray("documents").toObjectList().map { DocItem(it.clean("kind"), it.clean("file_name"), id = it.clean("id")) }
    var viewing by remember { mutableStateOf<DocItem?>(null) }
    var removing by remember { mutableStateOf<DocItem?>(null) }
    DocumentRows(
        docs, canChange = !profile.optBoolean("verified"), busy = session.busy, kinds = kinds,
        onPicked = { kind, file ->
            if (session.busy) session.message = "Please wait a moment, then upload again"
            else run {
                uploadDoc(session, staffId, kind.id, file)
                session.message = "${kind.label} uploaded"
                reload()
            }
        },
        onOpen = { viewing = it }, onRemove = { removing = it }, onError = { session.message = it }
    )
    viewing?.let { d -> DocViewer(d, session.token) { viewing = null } }
    removing?.let { d ->
        RoyalDialog(kicker = "Document", title = "Delete this file?", onDismiss = { removing = null }, confirm = "Delete", onConfirm = {
            removing = null
            run {
                request("/staff/documents/remove", session.token, JSONObject().put("requestId", newRequestId()).put("documentId", d.id))
                session.message = "File deleted"
                reload()
            }
        }) { Text(d.name.ifBlank { "This file" } + " will be deleted from the server.", color = Muted2) }
    }
}

/** Full-screen view of a photo (pinch to zoom) or the pages of a PDF. */
@Composable
internal fun DocViewer(doc: DocItem, token: String, base: String = STAFF_DOCS, onClose: () -> Unit) {
    val context = LocalContext.current
    var pages by remember { mutableStateOf<List<Bitmap>?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(doc) {
        try {
            val bytes = doc.file?.bytes ?: requestBytes(base + doc.id, token)
            pages = withContext(Dispatchers.IO) {
                if (bytes.size > 5 && String(bytes, 0, 5, Charsets.ISO_8859_1) == "%PDF-") renderPdf(context, bytes)
                else listOfNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            }
            if (pages.isNullOrEmpty()) error = "Could not open this file"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not open this file"
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(NavyDeep).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(DocKinds.firstOrNull { it.id == doc.kind }?.label ?: "Document", color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White) }
            }
            val list = pages.orEmpty()
            when {
                error.isNotEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(error, color = Color.White) }
                list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = GoldSoft) }
                list.size == 1 -> {
                    var scale by remember { mutableFloatStateOf(1f) }
                    var shift by remember { mutableStateOf(Offset.Zero) }
                    val state = rememberTransformableState { zoom, pan, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        shift = if (scale == 1f) Offset.Zero else shift + pan
                    }
                    Image(
                        list[0].asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().transformable(state).graphicsLayer { scaleX = scale; scaleY = scale; translationX = shift.x; translationY = shift.y }
                    )
                }
                else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(list) { p -> Image(p.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth()) }
                    item { Box(Modifier.height(24.dp)) }
                }
            }
        }
    }
}
