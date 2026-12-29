// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import androidx.compose.runtime.Immutable
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONObject

@Immutable
internal data class DepartmentNode(
    val department: Record,
    val depth: Int,
    val people: PersistentList<Record>,
)

private fun JSONObject.refs(key: String): List<String> {
    val values = optJSONArray(key) ?: return emptyList()
    return (0 until values.length()).mapNotNull { values.opt(it) as? String }
}

internal fun Record.supervisedBy(person: String): Boolean =
    person.isNotBlank() && (attr("teamLead") == person || person in JSONObject(json).refs("managers"))

internal fun Record.teamRole(person: String): String {
    val data = JSONObject(json)
    return when {
        attr("teamLead") == person -> "Team lead"
        person in data.refs("managers") -> "Manager"
        else -> "Member"
    }
}

private fun Record.team(
    people: Map<String, Record>,
    assigned: List<Record>,
): PersistentList<Record> {
    val row = JSONObject(json)
    val leads = listOf(attr("teamLead")) + row.refs("managers")
    val members = (leads + row.refs("members")).mapNotNull(people::get)
    return (members + assigned).distinctBy { it.id }.toPersistentList()
}

/** Preserve disconnected branches and visit each ID once, including malformed cyclic hierarchies. */
internal fun organizationChart(
    departments: List<Record>,
    staff: List<Record>,
): PersistentList<DepartmentNode> {
    val visible = departments.filter { it.type == DEPARTMENT && !it.archived() }.sortedBy { it.title }
    val ids = visible.map { it.id }.toSet()
    val children = visible.groupBy { it.attr("parent") }
    val roots = visible.filter { it.attr("parent") !in ids }
    val people = staff.filter { it.type == PERSON }.associateBy { it.id }
    val assigned = people.values.groupBy { it.department() }
    val seen = mutableSetOf<String>()
    val result = mutableListOf<DepartmentNode>()
    val pending = ArrayDeque<Pair<Record, Int>>()
    for (start in roots + visible) {
        pending.addLast(start to 0)
        while (pending.isNotEmpty()) {
            val (department, depth) = pending.removeLast()
            if (!seen.add(department.id)) continue
            val members = department.team(people, assigned[department.id].orEmpty())
            result.add(DepartmentNode(department, depth, members))
            children[department.id].orEmpty().asReversed().forEach { pending.addLast(it to depth + 1) }
        }
    }
    return result.toPersistentList()
}
