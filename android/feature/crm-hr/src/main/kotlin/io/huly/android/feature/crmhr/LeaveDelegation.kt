// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import androidx.compose.runtime.Immutable
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.checkMemberAccess
import io.huly.android.core.enginebridge.match
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.toPersistentSet
import java.time.LocalDate
import java.time.ZoneId

internal const val HEAD = "hr:ids:Head"

@Immutable
internal data class LeaveAuthority(
    val manager: Record,
    val departments: PersistentSet<String>,
) {
    fun permits(
        staff: Record,
        account: String,
    ): Boolean =
        manager.type == PERSON && manager.id.isNotBlank() && account.isNotBlank() &&
            manager.attr("personUuid") == account && manager.employee(account)?.active == true &&
            staff.type == PERSON && staff.id != manager.id && staff.employee(account)?.active == true &&
            staff.department() in departments
}

/** Only departments reachable from Head count. A gap, archived parent or cycle must never grant authority. */
internal fun authority(
    manager: Record,
    departments: List<Record>,
): LeaveAuthority {
    val current = departments.filter { it.type == DEPARTMENT && !it.archived() }
    val children = current.groupBy { it.attr("parent") }
    val todo = ArrayDeque<Pair<Record, Boolean>>()
    current.singleOrNull { it.id == HEAD && it.attr("parent").isBlank() }?.let { todo.add(it to false) }
    val seen = mutableSetOf<String>()
    val allowed = mutableSetOf<String>()
    while (todo.isNotEmpty()) {
        val (dept, granted) = todo.removeLast()
        if (!seen.add(dept.id)) continue
        val managed = granted || dept.supervisedBy(manager.id)
        if (managed) allowed.add(dept.id)
        children[dept.id].orEmpty().forEach { todo.add(it to managed) }
    }
    return LeaveAuthority(manager, allowed.toPersistentSet())
}

private suspend fun chain(
    department: String,
    fetch: suspend (Query) -> List<Record>,
): List<Record> {
    val path = mutableMapOf<String, Record>()
    var id = department
    while (id.isNotBlank()) {
        require(id !in path)
        val item = fetch(match(DEPARTMENT, "_id", id)).single()
        require(item.id == id && item.type == DEPARTMENT && !item.archived())
        path[id] = item
        id = item.attr("parent")
    }
    return path.values.toList()
}

internal suspend fun LeaveDraft.delegatedChange(
    user: Membership,
    role: String,
    today: LocalDate,
    zone: ZoneId,
    fetch: suspend (Query) -> List<Record>,
): Change {
    require(!user.readOnly && user.account.isNotBlank())
    require(dates.first >= today.withDayOfMonth(1).toEpochDay() || role in setOf("OWNER", "ADMIN"))
    val manager = fetch(match(PERSON, "personUuid", user.account)).single()
    val current = fetch(match(PERSON, "_id", staff.id)).single()
    require(current.id == staff.id && current.department() == staff.department())
    val type = fetch(match(REQUEST_TYPE, "_id", category.id)).single()
    require(type.id == category.id)
    checkAvailability(fetch)
    val grant = authority(manager, chain(current.department(), fetch))
    require(grant.permits(current, user.account))
    return copy(staff = current, category = type).change(user, zone, grant)
}

internal suspend fun Collaboration.fileForStaff(
    expected: Membership,
    draft: LeaveDraft,
) {
    require(!expected.readOnly && actor() == expected.primary)
    draft.checkAvailability(data::query)
    val change =
        checkMemberAccess {
            require(user.primary == expected.primary && user.account == expected.account)
            val zone = ZoneId.systemDefault()
            draft.delegatedChange(user, role, LocalDate.now(zone), zone) { query(it) }
        }
    data.write(change)
}
