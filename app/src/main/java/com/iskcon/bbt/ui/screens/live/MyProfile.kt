package com.iskcon.bbt.ui.screens.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.BbtAdminTheme
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.Success
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/**
 * Everyone's own profile: all the joining-form details and documents, editable until the admin verifies and locks them.
 * The super admin has a short one: name, mobile, date of birth, photo, username and password.
 */
@Composable
internal fun MyProfileScreen(session: LiveSession, run: (suspend () -> Unit) -> Unit, embedded: Boolean = false, onClose: () -> Unit) = BbtAdminTheme {
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var form by remember { mutableStateOf<StaffForm?>(null) }
    var saved by remember { mutableStateOf("") }
    var savedMobile by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var password by remember { mutableStateOf("") }
    var leaving by remember { mutableStateOf(false) }

    /** [fresh] also refills the form; after an upload only the documents change, so typed text stays. */
    suspend fun load(fresh: Boolean) {
        val d = JSONObject(request("/me/profile", session.token))
        val lockChanged = data?.optBoolean("verified") != d.optBoolean("verified")
        data = d
        if (fresh || lockChanged || form == null) {
            val f = StaffForm(d.optJSONObject("profile"))
            form = f
            saved = f.putInto(JSONObject(), false).toString()
            savedMobile = f.mobile
            password = ""
        }
    }
    LaunchedEffect(attempt, ProfileTabs.reload) {
        error = ""
        try { load(form.let { it == null || it.putInto(JSONObject(), false).toString() == saved }) } // typed text stays
        catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Could not load your profile" }
    }

    val f = form
    val d = data
    val locked = d?.optBoolean("verified") == true
    val boss = session.isSuperAdmin
    val dirty = f != null && f.putInto(JSONObject(), false).toString() != saved
    val needsPassword = boss && f != null && f.mobile.trim() != savedMobile
    fun back() { if (dirty) leaving = true else { session.message = ""; onClose() } }
    BackHandler(enabled = !embedded) { back() }
    if (embedded) {
        SideEffect { ProfileTabs.unsaved = dirty }
        DisposableEffect(Unit) { onDispose { ProfileTabs.unsaved = false } }
    }

    Column(Modifier.fillMaxSize().background(Ivory).then(if (embedded) Modifier.padding(top = 12.dp) else Modifier.statusBarsPadding().navigationBarsPadding().imePadding())) {
        if (!embedded) MoreBackRow("My profile", { back() }, Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
        if (session.busy && !embedded) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold, trackColor = GoldSoft.copy(alpha = 0.4f))
        if (f == null || d == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (error.isEmpty()) CircularProgressIndicator(color = Navy)
                else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error, color = Danger)
                    TextButton(onClick = { attempt++ }) { Text("Try again") }
                }
            }
        } else {
            val p = d.optJSONObject("profile")
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(RoyalNavy)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        PhotoAvatar(
                            f.fullName.ifBlank { session.username }, 84.dp, rememberStaffPhoto(d.optJSONArray("documents").toObjectList().firstOrNull { it.optString("kind") == "photo" }.clean("id"), session.token),
                            enabled = !session.busy, locked = if (locked) "Your photo is locked. Ask the admin to unlock your profile" else null, onError = { session.message = it }
                        ) { file -> run { uploadDoc(session, null, "photo", file); load(false); session.message = "Photo saved" } }
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(f.fullName.ifBlank { session.username }, color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(roleLabel(session.role) + " • @" + session.username, color = GoldSoft, style = MaterialTheme.typography.bodySmall)
                            if (!boss) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (locked) Icons.Filled.Verified else Icons.Filled.Lock, contentDescription = null, tint = if (locked) Success else GoldSoft, modifier = Modifier.size(16.dp))
                                Text(if (locked) " Verified and locked" else " Not verified yet", color = Color.White, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                PasswordPanel(session, run)
                if (locked) Text("The admin has checked your details. Fields with a lock and all documents can be changed only after the admin unlocks them.", color = Muted2, style = MaterialTheme.typography.bodySmall)
                else RequiredLegend()

                if (boss) RoyalPanel("Your account", icon = Icons.Filled.Person) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LockedValue("Username", session.username)
                        RoyalField(f.fullName, { f.fullName = it }, "Name *")
                        RoyalField(f.mobile, { f.mobile = it }, "Mobile * (WhatsApp number, also for login)", keyboard = KeyboardType.Phone)
                        RoyalDateField("Date of birth (optional)", f.dob, { f.dob = it }, Modifier.fillMaxWidth(), clearable = true, maxDate = todayIst())
                        if (needsPassword) RoyalPasswordField(password, { password = it }, "Current password * (needed for this change)")
                    }
                } else {
                    key(f) { StaffFormPanels(f, locked, mobileRequired = true) }
                    RoyalPanel("Documents", icon = Icons.Filled.Description) {
                        ServerDocuments(session, null, d, run, kinds = PaperKinds) { load(false) }
                    }
                    RoyalPanel("Set by the admin", icon = Icons.Filled.Badge) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LockedValue("Role", roleLabel(session.role))
                            LockedValue("Date of joining", p.clean("date_of_joining").let { if (it.isBlank()) "" else prettyDate(it) })
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            val problem = when {
                !dirty || locked -> null
                needsPassword && password.isEmpty() -> f.problem(true) ?: "Type your current password to save this change"
                else -> f.problem(true)
            }
            val note = problem ?: if (embedded) "" else session.message // the page around it shows the message
            if (note.isNotEmpty()) Text(note, color = if (problem != null) Danger else Navy, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            RoyalSaveBar(dirty, "Save", enabled = problem == null && !session.busy, onSave = {
                run {
                    val body = f.putInto(JSONObject().put("requestId", newRequestId()), locked)
                    if (password.isNotEmpty()) body.put("currentPassword", password)
                    val r = JSONObject(request("/me/profile", session.token, body))
                    r.clean("displayName").takeIf { it.isNotEmpty() }?.let { session.displayName = it }
                    load(true)
                    session.message = "Profile saved"
                }
            }, onCancel = { form = StaffForm(p); password = "" })
        }
    }
    if (leaving) RoyalDialog(
        kicker = "My profile", title = "Leave without saving?", onDismiss = { leaving = false },
        confirm = "Leave", onConfirm = { leaving = false; session.message = ""; onClose() }, dismiss = "Stay"
    ) { Text("The changes you typed are not saved yet.", color = Muted2) }
}

/** Everyone changes their own password here. It is saved by its own button, apart from the rest of the profile. */
@Composable
private fun PasswordPanel(session: LiveSession, run: (suspend () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val problem = when {
        new.isEmpty() -> ""
        new.length < 8 -> "At least 8 characters"
        new.trim() != new -> "No space at the start or end"
        again.isNotEmpty() && again != new -> "The two new passwords are not the same"
        else -> ""
    }
    RoyalPanel("Password", icon = Icons.Filled.Lock, action = { TextButton(onClick = { open = !open }) { Text(if (open) "Close" else "Change", color = Navy) } }) {
        if (open) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            RoyalPasswordField(new, { new = it }, "New password (8 or more characters)")
            RoyalPasswordField(again, { again = it }, "New password again")
            RoyalPasswordField(now, { now = it }, "Current password")
            Text("Forgot the current one, or never had one? Log out, log in with the WhatsApp code, and leave it empty.", color = Muted2, style = MaterialTheme.typography.bodySmall)
            if (problem.isNotEmpty()) Text(problem, color = Danger, style = MaterialTheme.typography.bodySmall)
            GoldPill("Change password", enabled = new.isNotEmpty() && again == new && problem.isEmpty() && !session.busy) {
                run {
                    request("/me/profile", session.token, JSONObject().put("requestId", newRequestId()).put("newPassword", new).apply { if (now.isNotEmpty()) put("currentPassword", now) })
                    now = ""; new = ""; again = ""; open = false
                    session.message = "Password changed. Other phones have to log in again"
                }
            }
        }
    }
}
