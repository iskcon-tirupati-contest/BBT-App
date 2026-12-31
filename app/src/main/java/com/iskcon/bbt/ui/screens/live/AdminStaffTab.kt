package com.iskcon.bbt.ui.screens.live

import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Lock
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Navy
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class RoleOption(val label: String, val apiRole: String)

internal val createRoles = listOf(
    RoleOption("Staff (seller)", "seller"),
    RoleOption("Stall in-charge (sells too)", "stall_manager"),
    RoleOption("Stall manager (only allocates)", "allocation_manager"),
    RoleOption("Godown manager", "godown_manager"),
    RoleOption("Auditor", "auditor"),
    RoleOption("BBT admin (buying)", "bbt_admin")
)

/** Where the admin is in the directory. The page carries its own person, so a page that is sliding away still knows who it shows. */
private data class StaffPage(val depth: Int, val staffId: String? = null, val registrationId: String? = null)

/** Staff Directory: list → profile (history, documents, lock) → edit details. Shifts are assigned in Allocate. */
@Composable
fun AdminStaffTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var current by remember { mutableStateOf(StaffPage(0)) }
    // A tapped notification asks for the approvals: they are in the list.
    LaunchedEffect(session.openStaffId) { if (session.openStaffId.isNotEmpty()) { current = StaffPage(1, session.openStaffId); session.openStaffId = "" } }
    LaunchedEffect(session.showApprovals) { if (session.showApprovals) current = StaffPage(0) }
    AnimatedContent(
        targetState = current,
        transitionSpec = {
            if (targetState.depth > initialState.depth) (slideInHorizontally { it } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 } + fadeOut())
            else (slideInHorizontally { -it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { it } + fadeOut())
        },
        label = "staffNav"
    ) { page ->
        val id = page.staffId
        when {
            page.registrationId != null -> RegistrationScreen(
                session = session, id = page.registrationId, run = run, submit = submit, refreshAll = refreshAll,
                onBack = { session.showApprovals = true; current = StaffPage(0) } // back to the approvals, not to the staff list
            )
            page.depth == 2 -> StaffEditor(
                session = session,
                staffId = id,
                existing = id?.let { i -> session.staff.firstOrNull { it.optString("id") == i } },
                run = run,
                submit = submit,
                refreshAll = refreshAll,
                onBack = { current = if (id == null) StaffPage(0) else StaffPage(1, id) }
            )
            page.depth == 1 && id != null -> StaffProfileScreen(
                session = session,
                staffId = id,
                run = run,
                submit = submit,
                refreshAll = refreshAll,
                onEdit = { current = StaffPage(2, id) },
                onBack = { current = StaffPage(0) }
            )
            else -> StaffDirectoryList(
                session = session,
                onCreate = { current = StaffPage(2) },
                onOpen = { current = StaffPage(1, it) },
                onRefresh = { run { refreshAll() } },
                footer = { StaffBulkImport(session = session, run = run, submit = submit, refreshAll = refreshAll) },
                onRegistration = { current = StaffPage(1, registrationId = it) }
            )
        }
    }
}

@Composable
private fun StaffEditor(
    session: LiveSession,
    staffId: String?,
    existing: JSONObject?,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onBack: () -> Unit
) {
    val creating = staffId == null
    androidx.activity.compose.BackHandler { if (!session.busy) onBack() }

    val form = remember { StaffForm(existing) }
    var username by remember { mutableStateOf(existing.clean("username")) }
    var password by remember { mutableStateOf("") }
    var roleIdx by remember { mutableStateOf(createRoles.indexOfFirst { it.apiRole == existing?.optString("role") }.coerceAtLeast(0)) }
    // Employee code and places are hidden for now: an edit sends them back unchanged. Allocate adds the stall.
    val locationIds = remember { existing?.optJSONArray("location_ids").toStringList() }
    val employeeCode = remember { existing.clean("employee_code") }
    var dateJoining by remember { mutableStateOf(existing.clean("date_of_joining").take(10)) }
    // A new person has no account yet: their files wait here and go up right after "Create staff".
    var waiting by remember { mutableStateOf(emptyList<DocItem>()) }
    var viewing by remember { mutableStateOf<DocItem?>(null) }
    var photoId by remember { mutableStateOf(existing.clean("photo_id")) }

    val problem = when {
        creating && username.isBlank() -> "Username is required"
        creating && password.length < 8 -> "Password needs at least 8 characters"
        password.isNotEmpty() && password.length < 8 -> "New password needs at least 8 characters"
        else -> form.problem(mobileRequired = creating)
    }

    fun save() = run {
        val body = form.putInto(JSONObject(), locked = false)
            .put("role", createRoles[roleIdx].apiRole)
            .put("locationIds", JSONArray(locationIds))
            .put("dateOfJoining", dateJoining)
            .put("employeeCode", employeeCode)
        if (creating) {
            body.put("username", username.trim()).put("password", password)
            val id = JSONObject(request("/staff", session.token, body)).getString("id")
            // The account exists from here on: a failed upload must not send the admin back to create it again.
            val failed = mutableListOf<String>()
            waiting.forEach { d ->
                try { d.file?.let { uploadDoc(session, id, d.kind, it) } }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { failed.add(DocKinds.firstOrNull { it.id == d.kind }?.label ?: d.kind) }
            }
            session.message = "Staff created: ${username.trim()}" + if (failed.isEmpty()) "" else ". Not uploaded: ${failed.joinToString()}. Open the profile and upload again"
        } else {
            body.put("requestId", UUID.randomUUID().toString()).put("staffId", staffId)
            if (password.isNotBlank()) body.put("password", password)
            submit("/staff/update", body)
            session.message = "Updated ${form.fullName.trim()}"
        }
        try { refreshAll() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { session.message += ". Tap Refresh to see it in the list" }
        onBack()
    }

    Column(Modifier.fillMaxSize().background(Ivory)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MoreBackRow(if (creating) "New staff" else "Edit staff", { if (!session.busy) onBack() })

            // Name card: live avatar and role as you type.
            Box(Modifier.fillMaxWidth().staggerIn(0).clip(RoundedCornerShape(24.dp)).background(RoyalNavy).shine(periodMs = 5600, alpha = 0.10f)) {
                RotatingMandala(Modifier.size(170.dp).align(Alignment.CenterEnd).offset(x = 50.dp), alpha = 0.10f)
                Row(Modifier.align(Alignment.CenterStart).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val waitingPhoto = waiting.firstOrNull { it.kind == "photo" }?.file
                    PhotoAvatar(
                        form.fullName.ifBlank { username.ifBlank { "?" } }, 84.dp, rememberPicked(waitingPhoto) ?: rememberStaffPhoto(photoId, session.token), enabled = !session.busy,
                        locked = if (existing?.optBoolean("verified") == true) "Unlock the profile first, then change the photo" else null, onError = { session.message = it }
                    ) { file ->
                        if (creating) waiting = waiting.filter { it.kind != "photo" } + DocItem("photo", file.name, file = file)
                        else run {
                            uploadDoc(session, staffId, "photo", file)
                            session.message = "Photo saved"
                            refreshAll()
                            photoId = session.staff.firstOrNull { it.optString("id") == staffId }.clean("photo_id")
                        }
                    }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(if (creating) "NEW SEVAK" else "EDITING", color = GoldSoft, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text(form.fullName.ifBlank { "Full name" }, color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(createRoles[roleIdx].label, color = GoldSoft, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            RequiredLegend()

            RoyalPanel("Login & role", Modifier.staggerIn(1), icon = Icons.Filled.Lock) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (creating) RoyalField(username, { username = it }, "Username *") else KeyValue("Username", username)
                    RoyalPasswordField(password, { password = it }, if (creating) "Password * (8 or more characters)" else "New password (optional)")
                    Text("Role *", color = Muted2, style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        createRoles.forEachIndexed { i, opt -> RoyalToggle(opt.label, roleIdx == i) { roleIdx = i } }
                    }
                }
            }

            StaffFormPanels(form, locked = false, mobileRequired = creating)

            RoyalPanel("Documents", icon = Icons.Filled.Description) {
                if (creating) DocumentRows(
                    waiting, canChange = true, busy = session.busy, kinds = PaperKinds,
                    onPicked = { kind, file ->
                        val item = DocItem(kind.id, file.name, file = file)
                        waiting = (if (kind.many) waiting else waiting.filter { it.kind != kind.id }) + item
                    },
                    onOpen = { viewing = it }, onRemove = { d -> waiting = waiting.filter { it !== d } }, onError = { session.message = it }
                ) else Text("Go back to the profile to upload documents and to verify and lock them.", color = Muted2)
            }
            RoyalPanel("Joining (optional)", icon = Icons.Filled.CalendarMonth) {
                RoyalDateField("Date of joining", dateJoining, { dateJoining = it }, Modifier.fillMaxWidth(), clearable = true)
            }
            Spacer(Modifier.height(8.dp))
        }
        if (problem != null) Text(problem, color = Danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        RoyalSaveBar(
            visible = true, label = if (creating) "Create staff" else "Save changes",
            enabled = problem == null && !session.busy && session.pending.isEmpty(),
            onSave = { save() }, cancelLabel = "Cancel", onCancel = { if (!session.busy) onBack() }
        )
    }
    viewing?.let { d -> DocViewer(d, session.token) { viewing = null } }
}

@Composable
internal fun RoyalPasswordField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Gold, unfocusedBorderColor = GoldSoft, focusedLabelColor = Navy, cursorColor = Navy,
            focusedContainerColor = Color.White, unfocusedContainerColor = Color.White
        ),
        modifier = Modifier.fillMaxWidth()
    )
}
