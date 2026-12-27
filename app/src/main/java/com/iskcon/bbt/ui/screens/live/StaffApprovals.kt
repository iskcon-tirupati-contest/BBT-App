package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/*
 * Pending approvals (admin): people who registered themselves on krishnacontest.org/staff_registration.
 * Approving makes the account and the server tells the person on WhatsApp; declining deletes their details and papers.
 */

private const val REGISTRATION_PAGE = "https://krishnacontest.org/staff_registration"
private const val REG_DOCS = "/registrations/documents/"

private fun sentOn(iso: String): String =
    runCatching { Instant.parse(iso).atZone(ZoneId.of("Asia/Kolkata")).format(DateTimeFormatter.ofPattern("d MMM, h:mm a")) }.getOrDefault("")

/** The list under Staff, Pending approvals. */
internal fun LazyListScope.approvals(session: LiveSession, onOpen: (String) -> Unit, onRefresh: () -> Unit) {
    item(key = "link") {
        val context = LocalContext.current
        RoyalPanel("Registration page", icon = Icons.Filled.Person) {
            Text("Send this link to people who want to join. They fill their details and papers there, and the form comes here.", color = Muted2, style = MaterialTheme.typography.bodyMedium)
            Text(REGISTRATION_PAGE.removePrefix("https://"), color = Navy, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 8.dp))
            IconPill(Icons.Filled.Share, "Share link") {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, "Hare Krishna! To join the BBT Tirupati team, please fill this form: $REGISTRATION_PAGE")
                runCatching { context.startActivity(android.content.Intent.createChooser(send, "Share link")) }
            }
        }
    }
    if (session.registrations.isEmpty()) item(key = "none") { RoyalEmpty(Icons.Filled.Groups, "No one is waiting for approval") }
    session.registrations.forEach { r ->
        val id = r.optString("id")
        item(key = "reg-$id") {
            Surface(shape = RoundedCornerShape(20.dp), color = Color.White, shadowElevation = 2.dp, border = BorderStroke(0.5.dp, GoldSoft), modifier = Modifier.fillMaxWidth().bouncyClick { onOpen(id) }) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    RingAvatar(r.optString("full_name"), 52.dp, rememberStaffPhoto(r.clean("photo_id"), session.token, REG_DOCS))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(r.optString("full_name"), color = Navy, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(r.optString("mobile") + " • sent " + sentOn(r.optString("submitted_at")), color = Muted2, style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Navy, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
    item(key = "again") {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) { IconPill(Icons.Filled.Refresh, "Refresh", enabled = !session.busy, onClick = onRefresh) }
    }
}

/** One registration: details, papers, then approve or decline. */
@Composable
internal fun RegistrationScreen(
    session: LiveSession, id: String, run: (suspend () -> Unit) -> Unit, submit: suspend (String, JSONObject) -> JSONObject, refreshAll: suspend () -> Unit, onBack: () -> Unit
) {
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var username by remember { mutableStateOf("") }
    var roleIdx by remember { mutableIntStateOf(0) }
    var viewing by remember { mutableStateOf<DocItem?>(null) }
    var approving by remember { mutableStateOf(false) }
    var declining by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }
    androidx.activity.compose.BackHandler { if (!session.busy) onBack() }
    LaunchedEffect(id, attempt) {
        error = ""
        try {
            val d = JSONObject(request("/registrations/$id", session.token))
            data = d
            username = d.clean("suggestedUsername")
        } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Could not load this registration" }
    }
    suspend fun finish(text: String) {
        session.registrations = session.registrations.filter { it.optString("id") != id }
        try { refreshAll() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        session.message = text
        onBack()
    }

    val d = data
    val p = d?.optJSONObject("profile")
    val name = p.clean("full_name")
    Column(Modifier.fillMaxSize().background(Ivory)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MoreBackRow("New registration", { if (!session.busy) onBack() })
            if (d == null || p == null) {
                if (error.isEmpty()) CircularProgressIndicator(color = Navy, modifier = Modifier.align(Alignment.CenterHorizontally).padding(40.dp))
                else { Text(error, color = Danger); TextButton(onClick = { attempt++ }) { Text("Try again") } }
                return@Column
            }
            val docs = d.optJSONArray("documents").toObjectList().map { DocItem(it.clean("kind"), it.clean("file_name"), id = it.clean("id")) }
            val photo = docs.firstOrNull { it.kind == "photo" }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(RoyalNavy).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.bouncyClick(enabled = photo != null) { viewing = photo }) { RingAvatar(name, 84.dp, rememberStaffPhoto(photo?.id, session.token, REG_DOCS)) }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(name, color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    Text(p.clean("mobile"), color = GoldSoft, style = MaterialTheme.typography.bodyMedium)
                    Text("Number confirmed on WhatsApp", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
                    Text("Sent " + sentOn(d.optString("submittedAt")), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
                }
            }
            val same = d.optJSONArray("sameName").toObjectList()
            if (same.isNotEmpty()) Text(
                "Check first: an account with this name already exists (" + same.joinToString { "@" + it.optString("username") + if (it.optBoolean("active")) "" else ", inactive" } + ").",
                color = Danger, fontWeight = FontWeight.SemiBold
            )
            RoyalPanel("Details", icon = Icons.Filled.Person) {
                val lines = listOf(
                    "Date of birth" to p.clean("date_of_birth").let { if (it.isEmpty()) "" else prettyDate(it) }, "Other mobile" to p.clean("alt_mobile"), "Address" to p.clean("present_address"),
                    "Blood group" to p.clean("blood_group"), "Marital status" to p.clean("marital_status"), "Dependents" to p.clean("dependents_count"),
                    "Two-wheeler" to when (p.opt("two_wheeler")) { true -> "Yes"; false -> "No"; else -> "" },
                    "Qualification" to p.clean("qualification"), "Specialization" to p.clean("specialization"), "University" to p.clean("university"), "Year passed" to p.clean("year_of_passing"),
                    "Grade" to p.clean("grade"), "Percentage" to p.clean("percentage"), "Last company" to p.clean("previous_company"), "Designation" to p.clean("previous_designation"),
                    "Experience" to p.clean("work_experience"), "Left on" to p.clean("date_of_resign").let { if (it.isEmpty()) "" else prettyDate(it) }
                ) + p.optJSONArray("references").toObjectList().mapIndexed { i, r -> "Reference ${i + 1}" to listOf("name", "relation", "mobile", "profession", "address").map { r.clean(it) }.filter { it.isNotEmpty() }.joinToString(" • ") }
                lines.filter { it.second.isNotEmpty() }.forEach { (k, v) ->
                    Row(Modifier.padding(vertical = 4.dp)) {
                        Text(k, color = Muted2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(120.dp))
                        Text(v, color = Navy, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    }
                }
            }
            RoyalPanel("Papers", icon = Icons.Filled.Description) {
                docs.forEach { doc ->
                    Row(Modifier.fillMaxWidth().bouncyClick { viewing = doc }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Description, contentDescription = null, tint = Navy, modifier = Modifier.size(20.dp))
                        Text(DocKinds.firstOrNull { it.id == doc.kind }?.label ?: doc.kind, color = Navy, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 10.dp))
                        Text("Open", color = Navy, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            RoyalPanel("Approve", icon = Icons.Filled.Check) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RoyalField(username, { username = it.filter { c -> !c.isWhitespace() } }, "Username *")
                    Text("Role *", color = Muted2, style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        createRoles.forEachIndexed { i, o -> RoyalToggle(o.label, roleIdx == i) { roleIdx = i } }
                    }
                    Text("They log in with this username and the password they chose, or with a WhatsApp code. Their details are saved as verified and locked.", color = Muted2, style = MaterialTheme.typography.bodySmall)
                    IconPill(Icons.Filled.Close, "Decline instead", Danger, enabled = !session.busy) { declining = true }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (d != null) RoyalSaveBar(
            visible = true, label = "Approve", enabled = username.length >= 3 && !session.busy && session.pending.isEmpty(),
            onSave = { approving = true }, cancelLabel = "Back", onCancel = { if (!session.busy) onBack() }
        )
    }
    viewing?.let { doc -> DocViewer(doc, session.token, REG_DOCS) { viewing = null } }
    if (approving) RoyalDialog(
        kicker = "Registration", title = "Approve $name?", onDismiss = { approving = false }, confirm = "Approve",
        onConfirm = {
            approving = false
            run {
                val r = submit("/registrations/approve", JSONObject().put("requestId", newRequestId()).put("registrationId", id).put("username", username.trim()).put("role", createRoles[roleIdx].apiRole))
                finish(if (r.optBoolean("messageSent")) "$name is approved and was told on WhatsApp" else "$name is approved. The WhatsApp message was not sent: tell them the username ${username.trim()}")
            }
        }
    ) {
        KeyValue("Username", username.trim())
        KeyValue("Role", createRoles[roleIdx].label)
        Text("The account is made now and they get a WhatsApp message.", color = Muted2)
    }
    if (declining) RoyalDialog(
        kicker = "Registration", title = "Decline $name?", onDismiss = { declining = false }, confirm = "Decline",
        onConfirm = {
            declining = false
            run {
                submit("/registrations/decline", JSONObject().put("requestId", newRequestId()).put("registrationId", id).put("reason", reason.trim()))
                finish("Declined $name")
            }
        }
    ) {
        Text("Their details and papers are deleted. They see your reason if they open the page again, and can send a new form. No WhatsApp message goes out.", color = Muted2)
        RoyalField(reason, { reason = it.take(300) }, "Reason (optional)", singleLine = false)
    }
}
