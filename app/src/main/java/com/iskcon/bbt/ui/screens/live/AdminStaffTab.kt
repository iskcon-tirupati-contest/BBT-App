package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.horizontalScroll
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
    RoleOption("Auditor", "auditor")
)

private data class RefDraft(
    var name: String = "",
    var relation: String = "",
    var mobile: String = "",
    var profession: String = "",
    var address: String = ""
)

@Composable
fun AdminStaffTab(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit
) {
    var editingId by remember { mutableStateOf<String?>(null) } // null = list; "" = create; uuid = edit
    if (editingId != null) {
        StaffEditor(
            session = session,
            staffId = editingId!!.ifBlank { null },
            existing = editingId!!.takeIf { it.isNotBlank() }?.let { id -> session.staff.firstOrNull { it.optString("id") == id } },
            run = run,
            submit = submit,
            refreshAll = refreshAll,
            onBack = { editingId = null }
        )
    } else {
        StaffDirectory(
            session = session,
            run = run,
            submit = submit,
            refreshAll = refreshAll,
            onCreate = { editingId = "" },
            onEdit = { editingId = it }
        )
    }
}

@Composable
private fun StaffDirectory(
    session: LiveSession,
    run: (suspend () -> Unit) -> Unit,
    submit: suspend (String, JSONObject) -> JSONObject,
    refreshAll: suspend () -> Unit,
    onCreate: () -> Unit,
    onEdit: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = session.staff.filter {
        val q = query.trim()
        if (q.isEmpty()) true
        else listOf("full_name", "display_name", "username", "mobile", "employee_code", "role")
            .any { k -> it.optString(k).contains(q, ignoreCase = true) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Staff", style = MaterialTheme.typography.headlineMedium, color = Navy, modifier = Modifier.weight(1f))
            Button(onClick = onCreate, enabled = !session.busy) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text(" Create")
            }
        }
        OutlinedTextField(
            query, { query = it }, label = { Text("Search name, mobile, username") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Text("${filtered.size} people", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        if (filtered.isEmpty()) {
            Text("No staff yet. Tap Create to add someone.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        filtered.forEach { member ->
            val id = member.optString("id")
            val role = member.optString("role")
            val active = member.optBoolean("active", true)
            val name = member.optString("full_name").ifBlank {
                member.optString("display_name").ifBlank { member.optString("username") }
            }
            val isSelf = id == session.actorId
            val editable = role != "super_admin"

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Navy)
                    Text(
                        "@${member.optString("username")} · $role · ${if (active) "active" else "inactive"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (active) Success else Danger
                    )
                    val mobile = member.optString("mobile")
                    if (mobile.isNotBlank()) Text("Mobile: $mobile", style = MaterialTheme.typography.bodySmall)
                    val join = member.optString("date_of_joining")
                    if (join.isNotBlank()) Text("Joined: $join", style = MaterialTheme.typography.bodySmall)
                    val stalls = member.optJSONArray("location_names").toStringList()
                    Text(
                        if (stalls.isEmpty()) "No stalls assigned"
                        else "Stalls: ${stalls.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (editable) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled = !session.busy, onClick = { onEdit(id) }) {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                                Text("Edit")
                            }
                            OutlinedButton(
                                enabled = !session.busy && session.pending.isEmpty() && !isSelf,
                                onClick = {
                                    run {
                                        submit(
                                            "/staff/active",
                                            JSONObject()
                                                .put("requestId", UUID.randomUUID().toString())
                                                .put("staffId", id)
                                                .put("active", !active)
                                        )
                                        session.message =
                                            if (active) "Deactivated ${member.optString("username")}"
                                            else "Activated ${member.optString("username")}"
                                        refreshAll()
                                    }
                                }
                            ) { Text(if (active) "Deactivate" else "Activate") }
                        }
                    }
                }
            }
        }

        StaffBulkImport(session = session, run = run, submit = submit, refreshAll = refreshAll)
        TextButton(onClick = { run { refreshAll() } }) { Text("Refresh") }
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
    var dob by remember { mutableStateOf(existing?.optString("date_of_birth").orEmpty()) }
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
    var dateResign by remember { mutableStateOf(existing?.optString("date_of_resign").orEmpty()) }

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
    var dateJoining by remember { mutableStateOf(existing?.optString("date_of_joining").orEmpty()) }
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

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text(if (creating) "Create staff" else "Edit staff", style = MaterialTheme.typography.headlineSmall, color = Navy)
        }

        SectionTitle("Login & role")
        OutlinedTextField(
            username, { username = it }, label = { Text("Username") }, singleLine = true,
            enabled = creating, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            password, { password = it },
            label = { Text(if (creating) "Password (12+)" else "New password (optional)") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(employeeCode, { employeeCode = it }, label = { Text("Employee code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Role", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            createRoles.forEachIndexed { i, opt ->
                FilterChip(selected = roleIdx == i, onClick = { roleIdx = i }, label = { Text(opt.label) })
            }
        }
        Text("Assigned locations", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            stalls.forEach { loc ->
                val id = loc.optString("id")
                FilterChip(
                    selected = id in locationIds,
                    onClick = { locationIds = if (id in locationIds) locationIds - id else locationIds + id },
                    label = { Text(loc.optString("name")) }
                )
            }
        }

        SectionTitle("Personal")
        Field(fullName, { fullName = it }, "Full name")
        Field(maritalStatus, { maritalStatus = it }, "Marital status")
        Field(dependents, { dependents = it }, "No. of dependents", KeyboardType.Number)
        Field(address, { address = it }, "Present address", singleLine = false)
        Field(dob, { dob = it }, "Date of birth (YYYY-MM-DD)")
        Field(mobile, { mobile = it }, "Mobile no", KeyboardType.Phone)
        Field(altMobile, { altMobile = it }, "Alt mobile no", KeyboardType.Phone)
        Field(bloodGroup, { bloodGroup = it }, "Blood group")
        Text("Two wheeler driving", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Yes", "No").forEach { v ->
                FilterChip(selected = twoWheeler == v, onClick = { twoWheeler = v }, label = { Text(v) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = hasPhoto, onClick = { hasPhoto = !hasPhoto }, label = { Text("Passport photo on file") })
        }

        SectionTitle("Education")
        Field(qualification, { qualification = it }, "Qualification")
        Field(yearPassing, { yearPassing = it }, "Year of passing", KeyboardType.Number)
        Field(university, { university = it }, "University")
        Field(grade, { grade = it }, "Grade")
        Field(percentage, { percentage = it }, "%", KeyboardType.Decimal)
        Field(specialization, { specialization = it }, "Specialization")

        SectionTitle("Previous experience")
        Field(prevCompany, { prevCompany = it }, "Previous company name")
        Field(prevDesignation, { prevDesignation = it }, "Designation")
        Field(workExp, { workExp = it }, "Work experience")
        Field(dateResign, { dateResign = it }, "Date of resign (YYYY-MM-DD)")

        SectionTitle("References (family / relatives)")
        refs.forEachIndexed { i, r ->
            Text("Reference ${i + 1}", style = MaterialTheme.typography.titleSmall, color = Navy)
            Field(r.name, { v -> refs = refs.toMutableList().also { list -> list[i] = r.copy(name = v) } }, if (i == 0) "Parents / name" else "Name")
            Field(r.relation, { v -> refs = refs.toMutableList().also { list -> list[i] = r.copy(relation = v) } }, "Relation")
            Field(r.mobile, { v -> refs = refs.toMutableList().also { list -> list[i] = r.copy(mobile = v) } }, "Mobile no", KeyboardType.Phone)
            Field(r.profession, { v -> refs = refs.toMutableList().also { list -> list[i] = r.copy(profession = v) } }, "Profession")
            Field(r.address, { v -> refs = refs.toMutableList().also { list -> list[i] = r.copy(address = v) } }, "Address", singleLine = false)
        }

        SectionTitle("Documents received")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = docResume, onClick = { docResume = !docResume }, label = { Text("Resume") })
            FilterChip(selected = docBank, onClick = { docBank = !docBank }, label = { Text("Bank pass book") })
            FilterChip(selected = docAadhar, onClick = { docAadhar = !docAadhar }, label = { Text("Aadhar") })
            FilterChip(selected = docRefAadhar, onClick = { docRefAadhar = !docRefAadhar }, label = { Text("Ref. Aadhar") })
        }
        Field(dateJoining, { dateJoining = it }, "Date of joining (YYYY-MM-DD)")

        val canSave = !session.busy && session.pending.isEmpty() &&
            fullName.isNotBlank() &&
            (if (creating) username.isNotBlank() && password.length >= 12 else (password.isEmpty() || password.length >= 12))

        Button(
            enabled = canSave,
            onClick = {
                run {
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
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (creating) "Create staff" else "Save changes") }
        TextButton(onClick = onBack) { Text("Cancel") }
    }
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true
) {
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth()
    )
}
