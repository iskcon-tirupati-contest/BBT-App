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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Work
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Ivory
import com.iskcon.bbt.ui.theme.NavyDeep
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.iskcon.bbt.ui.theme.Success
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private data class RoleOption(val label: String, val apiRole: String)

private val createRoles = listOf(
    RoleOption("Staff (seller)", "seller"),
    RoleOption("Stall manager", "stall_manager"),
    RoleOption("Godown manager", "godown_manager"),
    RoleOption("Auditor", "auditor"),
    RoleOption("BBT admin (buying)", "bbt_admin")
)

private data class RefDraft(
    var name: String = "",
    var relation: String = "",
    var mobile: String = "",
    var profession: String = "",
    var address: String = ""
)

/** Staff Directory: list → profile (history, read-only) → edit details. Shifts are assigned in Allocate. */
@Composable
fun AdminStaffTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var viewingId by remember { mutableStateOf<String?>(null) }
    var editingId by remember { mutableStateOf<String?>(null) } // null = not editing; "" = create; uuid = edit
    val screen = when { editingId != null -> 2; viewingId != null -> 1; else -> 0 }
    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            if (targetState > initialState) (slideInHorizontally { it } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 } + fadeOut())
            else (slideInHorizontally { -it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { it } + fadeOut())
        },
        label = "staffNav"
    ) { page ->
        when (page) {
            2 -> StaffEditor(
                session = session,
                staffId = editingId!!.ifBlank { null },
                existing = editingId!!.takeIf { it.isNotBlank() }?.let { id -> session.staff.firstOrNull { it.optString("id") == id } },
                run = run,
                submit = submit,
                refreshAll = refreshAll,
                onBack = { editingId = null }
            )
            1 -> StaffProfileScreen(
                session = session,
                staffId = viewingId.orEmpty(),
                run = run,
                submit = submit,
                refreshAll = refreshAll,
                onEdit = { editingId = viewingId },
                onBack = { viewingId = null }
            )
            else -> StaffDirectoryList(
                session = session,
                onCreate = { editingId = "" },
                onOpen = { viewingId = it },
                onRefresh = { run { refreshAll() } },
                footer = { StaffBulkImport(session = session, run = run, submit = submit, refreshAll = refreshAll) }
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
    androidx.activity.compose.BackHandler(onBack = onBack)
    val stalls = session.locations.filter { it.optString("kind") == "stall" || it.optString("kind") == "godown" }

    var username by remember { mutableStateOf(existing?.optString("username").orEmpty()) }
    var password by remember { mutableStateOf("") }
    var roleIdx by remember {
        mutableStateOf(
            createRoles.indexOfFirst { it.apiRole == existing?.optString("role") }.coerceAtLeast(0)
        )
    }
    var locationIds by remember {
        mutableStateOf(existing?.optJSONArray("location_ids").toStringList().toSet())
    }

    var fullName by remember { mutableStateOf(existing?.optString("full_name").orEmpty().ifBlank { existing?.optString("display_name").orEmpty() }) }
    var maritalStatus by remember { mutableStateOf(existing?.optString("marital_status").orEmpty()) }
    var dependents by remember { mutableStateOf(existing?.opt("dependents_count")?.toString()?.takeIf { it != "null" }.orEmpty()) }
    var address by remember { mutableStateOf(existing?.optString("present_address").orEmpty()) }
    var dob by remember { mutableStateOf(existing?.optString("date_of_birth")?.takeIf { it.length >= 10 }?.take(10).orEmpty()) }
    var mobile by remember { mutableStateOf(existing?.optString("mobile").orEmpty()) }
    var altMobile by remember { mutableStateOf(existing?.optString("alt_mobile").orEmpty()) }
    var bloodGroup by remember { mutableStateOf(existing?.optString("blood_group").orEmpty()) }
    var twoWheeler by remember {
        mutableStateOf(
            when (existing?.opt("two_wheeler")) {
                true, java.lang.Boolean.TRUE -> "Yes"
                false, java.lang.Boolean.FALSE -> "No"
                else -> ""
            }
        )
    }
    var hasPhoto by remember { mutableStateOf(existing?.optBoolean("has_passport_photo") == true) }

    var qualification by remember { mutableStateOf(existing?.optString("qualification").orEmpty()) }
    var yearPassing by remember { mutableStateOf(existing?.opt("year_of_passing")?.toString()?.takeIf { it != "null" }.orEmpty()) }
    var university by remember { mutableStateOf(existing?.optString("university").orEmpty()) }
    var grade by remember { mutableStateOf(existing?.optString("grade").orEmpty()) }
    var percentage by remember { mutableStateOf(existing?.opt("percentage")?.toString()?.takeIf { it != "null" }.orEmpty()) }
    var specialization by remember { mutableStateOf(existing?.optString("specialization").orEmpty()) }

    var prevCompany by remember { mutableStateOf(existing?.optString("previous_company").orEmpty()) }
    var prevDesignation by remember { mutableStateOf(existing?.optString("previous_designation").orEmpty()) }
    var workExp by remember { mutableStateOf(existing?.optString("work_experience").orEmpty()) }
    var dateResign by remember { mutableStateOf(existing?.optString("date_of_resign")?.takeIf { it.length >= 10 }?.take(10).orEmpty()) }

    val refsInit = existing?.optJSONArray("references")
    var refs by remember {
        mutableStateOf(List(3) { i ->
            val o = refsInit?.optJSONObject(i)
            RefDraft(
                name = o?.optString("name").orEmpty(),
                relation = o?.optString("relation").orEmpty(),
                mobile = o?.optString("mobile").orEmpty(),
                profession = o?.optString("profession").orEmpty(),
                address = o?.optString("address").orEmpty()
            )
        })
    }

    var docResume by remember { mutableStateOf(existing?.optBoolean("doc_resume") == true) }
    var docBank by remember { mutableStateOf(existing?.optBoolean("doc_bank_passbook") == true) }
    var docAadhar by remember { mutableStateOf(existing?.optBoolean("doc_aadhar") == true) }
    var docRefAadhar by remember { mutableStateOf(existing?.optBoolean("doc_reference_aadhar") == true) }
    var dateJoining by remember { mutableStateOf(existing?.optString("date_of_joining")?.takeIf { it.length >= 10 }?.take(10).orEmpty()) }
    var employeeCode by remember { mutableStateOf(existing?.optString("employee_code").orEmpty()) }

    fun buildBody(): JSONObject {
        val body = JSONObject()
            .put("fullName", fullName.trim())
            .put("displayName", fullName.trim())
            .put("role", createRoles[roleIdx].apiRole)
            .put("locationIds", JSONArray(locationIds.toList()))
            .put("maritalStatus", maritalStatus.trim())
            .put("presentAddress", address.trim())
            .put("dateOfBirth", dob.trim())
            .put("mobile", mobile.trim())
            .put("altMobile", altMobile.trim())
            .put("bloodGroup", bloodGroup.trim())
            .put("hasPassportPhoto", hasPhoto)
            .put("qualification", qualification.trim())
            .put("university", university.trim())
            .put("grade", grade.trim())
            .put("specialization", specialization.trim())
            .put("previousCompany", prevCompany.trim())
            .put("previousDesignation", prevDesignation.trim())
            .put("workExperience", workExp.trim())
            .put("dateOfResign", dateResign.trim())
            .put("docResume", docResume)
            .put("docBankPassbook", docBank)
            .put("docAadhar", docAadhar)
            .put("docReferenceAadhar", docRefAadhar)
            .put("dateOfJoining", dateJoining.trim())
        if (employeeCode.isNotBlank()) body.put("employeeCode", employeeCode.trim())
        dependents.trim().toIntOrNull()?.let { body.put("dependentsCount", it) }
        yearPassing.trim().toIntOrNull()?.let { body.put("yearOfPassing", it) }
        percentage.trim().toDoubleOrNull()?.let { body.put("percentage", it) }
        when (twoWheeler) {
            "Yes" -> body.put("twoWheeler", true)
            "No" -> body.put("twoWheeler", false)
        }
        body.put("references", JSONArray().also { arr ->
            refs.forEach { r ->
                arr.put(
                    JSONObject()
                        .put("name", r.name.trim())
                        .put("relation", r.relation.trim())
                        .put("mobile", r.mobile.trim())
                        .put("profession", r.profession.trim())
                        .put("address", r.address.trim())
                )
            }
        })
        return body
    }

    val canSave = !session.busy && session.pending.isEmpty() &&
        fullName.isNotBlank() &&
        (if (creating) username.isNotBlank() && password.length >= 8 else (password.isEmpty() || password.length >= 8))

    fun save() = run {
        val body = buildBody()
        if (creating) {
            body.put("username", username.trim()).put("password", password)
            request("/staff", session.token, body)
            session.message = "Staff created: ${username.trim()}"
        } else {
            body.put("requestId", UUID.randomUUID().toString()).put("staffId", staffId)
            if (password.isNotBlank()) body.put("password", password)
            submit("/staff/update", body)
            session.message = "Updated ${fullName.trim()}"
        }
        refreshAll()
        onBack()
    }

    Column(Modifier.fillMaxSize().background(Ivory)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MoreBackRow(if (creating) "New staff" else "Edit staff", onBack)

            // Name card: live avatar and role as you type.
            Box(
                Modifier.fillMaxWidth().staggerIn(0).clip(RoundedCornerShape(24.dp)).background(RoyalNavy).shine(periodMs = 5600, alpha = 0.10f)
            ) {
                RotatingMandala(Modifier.size(170.dp).align(Alignment.CenterEnd).offset(x = 50.dp), alpha = 0.10f)
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    RingAvatar(fullName.ifBlank { username.ifBlank { "?" } }, 60.dp)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(if (creating) "NEW SEVAK" else "EDITING", color = GoldSoft, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text(fullName.ifBlank { "Full name" }, color = Color.White, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(createRoles[roleIdx].label + if (employeeCode.isNotBlank()) " • $employeeCode" else "", color = GoldSoft, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            RoyalPanel("Login & role", Modifier.staggerIn(1), icon = Icons.Filled.Lock) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (creating) Field(username, { username = it }, "Username")
                    else KeyValue("Username", username)
                    RoyalPasswordField(password, { password = it }, if (creating) "Password (8+)" else "New password (optional, 8+)")
                    Field(employeeCode, { employeeCode = it }, "Employee code")
                    Text("Role", color = Muted2, style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        createRoles.forEachIndexed { i, opt -> RoyalToggle(opt.label, roleIdx == i) { roleIdx = i } }
                    }
                    Text("Works at", color = Muted2, style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        stalls.forEach { loc ->
                            val id = loc.optString("id")
                            RoyalToggle(loc.optString("name"), id in locationIds) { locationIds = if (id in locationIds) locationIds - id else locationIds + id }
                        }
                    }
                }
            }

            RoyalPanel("Personal", Modifier.staggerIn(2), icon = Icons.Filled.Person) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field(fullName, { fullName = it }, "Full name")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { Field(mobile, { mobile = it }, "Mobile", KeyboardType.Phone) }
                        Box(Modifier.weight(1f)) { Field(altMobile, { altMobile = it }, "Alt mobile", KeyboardType.Phone) }
                    }
                    RoyalDateField("Date of birth", dob, { dob = it }, Modifier.fillMaxWidth(), clearable = true, maxDate = todayIst())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { Field(bloodGroup, { bloodGroup = it }, "Blood group") }
                        Box(Modifier.weight(1f)) { Field(maritalStatus, { maritalStatus = it }, "Marital status") }
                    }
                    Field(dependents, { dependents = it }, "No. of dependents", KeyboardType.Number)
                    Field(address, { address = it }, "Present address", singleLine = false)
                    Text("Drives a two-wheeler", color = Muted2, style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Yes", "No").forEach { v -> RoyalToggle(v, twoWheeler == v) { twoWheeler = v } }
                    }
                }
            }

            RoyalPanel("Education", Modifier.staggerIn(3), icon = Icons.Filled.School) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field(qualification, { qualification = it }, "Qualification")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { Field(yearPassing, { yearPassing = it }, "Year passed", KeyboardType.Number) }
                        Box(Modifier.weight(1f)) { Field(percentage, { percentage = it }, "%", KeyboardType.Decimal) }
                    }
                    Field(university, { university = it }, "University")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { Field(grade, { grade = it }, "Grade") }
                        Box(Modifier.weight(1f)) { Field(specialization, { specialization = it }, "Specialization") }
                    }
                }
            }

            RoyalPanel("Previous work", Modifier.staggerIn(4), icon = Icons.Filled.Work) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field(prevCompany, { prevCompany = it }, "Company")
                    Field(prevDesignation, { prevDesignation = it }, "Designation")
                    Field(workExp, { workExp = it }, "Work experience")
                    RoyalDateField("Date of resign (previous job)", dateResign, { dateResign = it }, Modifier.fillMaxWidth(), clearable = true, maxDate = todayIst())
                }
            }

            RoyalPanel("References", Modifier.staggerIn(5), icon = Icons.Filled.Groups) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    refs.forEachIndexed { i, r ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(22.dp).clip(CircleShape).background(RoyalGold), contentAlignment = Alignment.Center) {
                                Text("${i + 1}", color = NavyDeep, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                            Text("  Reference ${i + 1}" + if (i == 0) " (parents)" else "", color = Navy, fontWeight = FontWeight.SemiBold)
                        }
                        Field(r.name, { v -> refs = refs.toMutableList().also { list -> list[i] = r.copy(name = v) } }, "Name")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) { Field(r.relation, { v -> refs = refs.toMutableList().also { list -> list[i] = r.copy(relation = v) } }, "Relation") }
                            Box(Modifier.weight(1f)) { Field(r.mobile, { v -> refs = refs.toMutableList().also { list -> list[i] = r.copy(mobile = v) } }, "Mobile", KeyboardType.Phone) }
                        }
                        Field(r.profession, { v -> refs = refs.toMutableList().also { list -> list[i] = r.copy(profession = v) } }, "Profession")
                        Field(r.address, { v -> refs = refs.toMutableList().also { list -> list[i] = r.copy(address = v) } }, "Address", singleLine = false)
                        if (i < refs.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(GoldSoft.copy(alpha = 0.6f)))
                    }
                }
            }

            RoyalPanel("Documents & joining", Modifier.staggerIn(6), icon = Icons.Filled.Description) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RoyalToggle("Resume", docResume) { docResume = !docResume }
                        RoyalToggle("Bank passbook", docBank) { docBank = !docBank }
                        RoyalToggle("Aadhaar", docAadhar) { docAadhar = !docAadhar }
                        RoyalToggle("Ref. Aadhaar", docRefAadhar) { docRefAadhar = !docRefAadhar }
                        RoyalToggle("Passport photo", hasPhoto) { hasPhoto = !hasPhoto }
                    }
                    RoyalDateField("Date of joining", dateJoining, { dateJoining = it }, Modifier.fillMaxWidth(), clearable = true)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        RoyalSaveBar(
            visible = true, label = if (creating) "Create staff" else "Save changes", enabled = canSave,
            onSave = { save() }, cancelLabel = "Cancel", onCancel = onBack
        )
    }
}

@Composable
private fun RoyalPasswordField(value: String, onChange: (String) -> Unit, label: String) {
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

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true
) {
    RoyalField(value, onChange, label, keyboard = keyboard, singleLine = singleLine)
}
