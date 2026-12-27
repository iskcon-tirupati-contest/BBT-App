package com.iskcon.bbt.ui.screens.live

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iskcon.bbt.ui.theme.Danger
import com.iskcon.bbt.ui.theme.Gold
import com.iskcon.bbt.ui.theme.GoldSoft
import com.iskcon.bbt.ui.theme.Navy
import com.iskcon.bbt.ui.theme.NavyDeep
import org.json.JSONArray
import org.json.JSONObject

/*
 * The staff joining form, shared by the admin (Add / Edit staff) and by each person (My profile).
 * "*" = required, "(optional)" = may stay empty. The server decides what is locked; the form only shows it.
 */

/** Text of a JSON field; "" when it is missing or null (optString would give the word "null"). */
internal fun JSONObject?.clean(key: String): String =
    if (this == null || isNull(key)) "" else optString(key).trim()

private val BloodGroups = listOf("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-")
private val MaritalStatuses = listOf("Single", "Married", "Widowed", "Divorced", "Separated")
private val DependentCounts = (0..10).map { it.toString() }

/** Indian mobile: 10 digits starting with 6 to 9, with or without +91 or 0 in front. */
internal fun validMobile(v: String): Boolean =
    v.filter { it.isDigit() }.replace(Regex("^(0091|91|0)(?=\\d{10}$)"), "").matches(Regex("[6-9]\\d{9}"))

internal data class RefDraft(
    val name: String = "", val relation: String = "", val mobile: String = "", val profession: String = "", val address: String = ""
)

internal class StaffForm(e: JSONObject?) {
    var fullName by mutableStateOf(e.clean("full_name").ifBlank { e.clean("display_name") })
    var mobile by mutableStateOf(e.clean("mobile"))
    var altMobile by mutableStateOf(e.clean("alt_mobile"))
    var dob by mutableStateOf(e.clean("date_of_birth").take(10))
    var bloodGroup by mutableStateOf(e.clean("blood_group"))
    var maritalStatus by mutableStateOf(e.clean("marital_status"))
    var dependents by mutableStateOf(e.clean("dependents_count"))
    var address by mutableStateOf(e.clean("present_address"))
    var twoWheeler by mutableStateOf(when (e?.opt("two_wheeler")) { true -> "Yes"; false -> "No"; else -> "" })

    var qualification by mutableStateOf(e.clean("qualification"))
    var yearPassing by mutableStateOf(e.clean("year_of_passing"))
    var university by mutableStateOf(e.clean("university"))
    var grade by mutableStateOf(e.clean("grade"))
    var percentage by mutableStateOf(e.clean("percentage"))
    var specialization by mutableStateOf(e.clean("specialization"))

    var prevCompany by mutableStateOf(e.clean("previous_company"))
    var prevDesignation by mutableStateOf(e.clean("previous_designation"))
    var workExp by mutableStateOf(e.clean("work_experience"))
    var dateResign by mutableStateOf(e.clean("date_of_resign").take(10))

    var refs by mutableStateOf(List(3) { i ->
        val o = e?.optJSONArray("references")?.optJSONObject(i)
        RefDraft(o.clean("name"), o.clean("relation"), o.clean("mobile"), o.clean("profession"), o.clean("address"))
    })

    /** Writes the fields into a request. [locked] fields are left out: the server keeps them as they are. */
    fun putInto(body: JSONObject, locked: Boolean): JSONObject {
        body.put("altMobile", altMobile.trim())
            .put("bloodGroup", bloodGroup.trim())
            .put("maritalStatus", maritalStatus.trim())
            .put("dependentsCount", dependents.trim().toIntOrNull() ?: JSONObject.NULL)
            .put("presentAddress", address.trim())
            .put("twoWheeler", when (twoWheeler) { "Yes" -> true; "No" -> false; else -> JSONObject.NULL })
        if (locked) return body
        return body.put("fullName", fullName.trim())
            .put("mobile", mobile.trim())
            .put("dateOfBirth", dob)
            .put("qualification", qualification.trim())
            .put("yearOfPassing", yearPassing.trim().toIntOrNull() ?: JSONObject.NULL)
            .put("university", university.trim())
            .put("grade", grade.trim())
            .put("percentage", percentage.trim().toDoubleOrNull() ?: JSONObject.NULL)
            .put("specialization", specialization.trim())
            .put("previousCompany", prevCompany.trim())
            .put("previousDesignation", prevDesignation.trim())
            .put("workExperience", workExp.trim())
            .put("dateOfResign", dateResign)
            .put("references", JSONArray().also { arr ->
                refs.forEach { r ->
                    arr.put(
                        JSONObject().put("name", r.name.trim()).put("relation", r.relation.trim()).put("mobile", r.mobile.trim())
                            .put("profession", r.profession.trim()).put("address", r.address.trim())
                    )
                }
            })
    }

    /** What still stops saving, in plain words; null when the form is fine. */
    fun problem(mobileRequired: Boolean): String? = when {
        fullName.isBlank() -> "Full name is required"
        mobileRequired && mobile.isBlank() -> "Mobile number is required"
        mobile.isNotBlank() && !validMobile(mobile) -> "Mobile number must have 10 digits"
        altMobile.isNotBlank() && !validMobile(altMobile) -> "Other mobile number must have 10 digits"
        dependents.isNotBlank() && dependents.toIntOrNull()?.let { it in 0..50 } != true -> "No. of dependents must be 0 to 50"
        yearPassing.isNotBlank() && yearPassing.toIntOrNull()?.let { it in 1950..2100 } != true -> "Check the year passed"
        percentage.isNotBlank() && percentage.toDoubleOrNull()?.let { it in 0.0..100.0 } != true -> "Percentage must be 0 to 100"
        else -> null
    }
}

/** One line that explains the marks. */
@Composable
internal fun RequiredLegend(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("*", color = Danger, fontWeight = FontWeight.Bold)
        Text(" Required.  Everything marked (optional) can stay empty.", color = Muted2, style = MaterialTheme.typography.bodySmall)
    }
}

/** Tap-to-choose field. "Other" opens a text field for a value that is not in the list. */
@Composable
internal fun RoyalDropdown(
    label: String, value: String, options: List<String>, onChange: (String) -> Unit,
    modifier: Modifier = Modifier, keyboard: KeyboardType = KeyboardType.Text
) {
    var open by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(value.isNotBlank() && value !in options) }
    val has = value.isNotBlank() || typing
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            Surface(
                Modifier.fillMaxWidth().bouncyClick { open = true },
                shape = RoundedCornerShape(14.dp), color = Color.White, border = BorderStroke(1.dp, if (has) Gold else GoldSoft)
            ) {
                Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(label, color = Muted2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (typing) "Other" else value.ifBlank { "Choose" }, color = if (has) Navy else Muted2,
                            style = MaterialTheme.typography.bodyMedium, fontWeight = if (has) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1
                        )
                    }
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = Navy)
                }
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { o ->
                    DropdownMenuItem(
                        text = { Text(o, color = Navy, fontWeight = if (!typing && o == value) FontWeight.Bold else FontWeight.Normal) },
                        onClick = { typing = false; open = false; onChange(o) }
                    )
                }
                DropdownMenuItem(text = { Text("Other (type it)", color = Navy) }, onClick = { typing = true; open = false; onChange("") })
                if (has) DropdownMenuItem(text = { Text("Clear", color = Danger) }, onClick = { typing = false; open = false; onChange("") })
            }
        }
        if (typing) RoyalField(value, onChange, "Type it here", keyboard = keyboard)
    }
}

/** A value the person can see but not change, with a small lock. */
@Composable
internal fun LockedValue(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Navy.copy(alpha = 0.05f)).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Muted2, style = MaterialTheme.typography.labelSmall)
            Text(value.ifBlank { "—" }, color = Navy, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        Icon(Icons.Filled.Lock, contentDescription = "Locked", tint = Muted2, modifier = Modifier.size(16.dp))
    }
}

private const val OPT = " (optional)"

/** Personal, education, previous work and references. With [locked] the verified details are shown read-only. */
@Composable
internal fun StaffFormPanels(f: StaffForm, locked: Boolean, mobileRequired: Boolean) {
    val gap = Arrangement.spacedBy(10.dp)
    RoyalPanel("Personal", icon = Icons.Filled.Person) {
        Column(verticalArrangement = gap) {
            if (locked) {
                LockedValue("Full name", f.fullName)
                LockedValue("Mobile", f.mobile)
            } else {
                RoyalField(f.fullName, { f.fullName = it }, "Full name *")
                RoyalField(f.mobile, { f.mobile = it }, "Mobile" + if (mobileRequired) " *" else OPT, keyboard = KeyboardType.Phone)
            }
            RoyalField(f.altMobile, { f.altMobile = it }, "Other mobile$OPT", keyboard = KeyboardType.Phone)
            if (locked) LockedValue("Date of birth", if (f.dob.isBlank()) "" else prettyDate(f.dob))
            else RoyalDateField("Date of birth$OPT", f.dob, { f.dob = it }, Modifier.fillMaxWidth(), clearable = true, maxDate = todayIst())
            RoyalDropdown("Blood group$OPT", f.bloodGroup, BloodGroups, { f.bloodGroup = it.take(30) })
            RoyalDropdown("Marital status$OPT", f.maritalStatus, MaritalStatuses, { f.maritalStatus = it.take(40) })
            RoyalDropdown("No. of dependents$OPT", f.dependents, DependentCounts, { v -> f.dependents = v.filter { it.isDigit() }.take(2) }, keyboard = KeyboardType.Number)
            RoyalField(f.address, { f.address = it }, "Present address$OPT", singleLine = false)
            Text("Drives a two-wheeler$OPT", color = Muted2, style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Yes", "No").forEach { v -> RoyalToggle(v, f.twoWheeler == v) { f.twoWheeler = if (f.twoWheeler == v) "" else v } }
            }
        }
    }
    RoyalPanel("Education" + if (locked) "" else OPT, icon = Icons.Filled.School) {
        Column(verticalArrangement = gap) {
            if (locked) {
                LockedValue("Qualification", f.qualification)
                LockedValue("Year passed", f.yearPassing)
                LockedValue("University", f.university)
                LockedValue("Grade / percentage", listOf(f.grade, f.percentage.takeIf { it.isNotBlank() }?.let { "$it%" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" • "))
                LockedValue("Specialization", f.specialization)
            } else {
                RoyalField(f.qualification, { f.qualification = it }, "Qualification")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoyalField(f.yearPassing, { v -> f.yearPassing = v.filter { it.isDigit() }.take(4) }, "Year passed", Modifier.weight(1f), KeyboardType.Number)
                    RoyalField(f.percentage, { v -> f.percentage = v.filter { it.isDigit() || it == '.' }.take(6) }, "Percentage", Modifier.weight(1f), KeyboardType.Decimal)
                }
                RoyalField(f.university, { f.university = it }, "University")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoyalField(f.grade, { f.grade = it }, "Grade", Modifier.weight(1f))
                    RoyalField(f.specialization, { f.specialization = it }, "Specialization", Modifier.weight(1f))
                }
            }
        }
    }
    RoyalPanel("Work experience" + if (locked) "" else OPT, icon = Icons.Filled.Work) {
        Column(verticalArrangement = gap) {
            if (locked) {
                LockedValue("Company", f.prevCompany)
                LockedValue("Designation", f.prevDesignation)
                LockedValue("Experience", f.workExp)
                LockedValue("Left on", if (f.dateResign.isBlank()) "" else prettyDate(f.dateResign))
            } else {
                RoyalField(f.prevCompany, { f.prevCompany = it }, "Company")
                RoyalField(f.prevDesignation, { f.prevDesignation = it }, "Designation")
                RoyalField(f.workExp, { f.workExp = it }, "Experience (for example 2 years)")
                RoyalDateField("Left on", f.dateResign, { f.dateResign = it }, Modifier.fillMaxWidth(), clearable = true, maxDate = todayIst())
            }
        }
    }
    RoyalPanel("References" + if (locked) "" else OPT, icon = Icons.Filled.Groups) {
        Column(verticalArrangement = gap) {
            if (locked && f.refs.all { it.name.isBlank() && it.mobile.isBlank() }) Text("None given", color = Muted2)
            f.refs.forEachIndexed { i, r ->
                if (locked) {
                    if (r.name.isNotBlank() || r.mobile.isNotBlank())
                        LockedValue("Reference ${i + 1}", listOf(r.name, r.relation, r.mobile, r.profession, r.address).filter { it.isNotBlank() }.joinToString(" • "))
                } else {
                    fun set(n: RefDraft) { f.refs = f.refs.toMutableList().also { it[i] = n } }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(RoyalGold), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", color = NavyDeep, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                        Text("  Reference ${i + 1}" + if (i == 0) " (parents)" else "", color = Navy, fontWeight = FontWeight.SemiBold)
                    }
                    RoyalField(r.name, { set(r.copy(name = it)) }, "Name")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RoyalField(r.relation, { set(r.copy(relation = it)) }, "Relation", Modifier.weight(1f))
                        RoyalField(r.mobile, { set(r.copy(mobile = it)) }, "Mobile", Modifier.weight(1f), KeyboardType.Phone)
                    }
                    RoyalField(r.profession, { set(r.copy(profession = it)) }, "Profession")
                    RoyalField(r.address, { set(r.copy(address = it)) }, "Address", singleLine = false)
                    if (i < f.refs.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(GoldSoft.copy(alpha = 0.6f)))
                }
            }
        }
    }
}
