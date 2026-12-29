// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import androidx.compose.runtime.Immutable
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.CollectionLink
import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.documentId
import io.huly.android.core.enginebridge.match
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

internal const val STAFF = "hr:mixin:Staff"
internal const val DEPARTMENT = "hr:class:Department"
internal const val REQUEST = "hr:class:Request"
internal const val REQUEST_TYPE = "hr:class:RequestType"
private const val WORKSPACE = "core:space:Workspace"
private const val SECONDS_PER_MINUTE = 60
private const val WINDOW = 200

internal fun Record.department(): String = JSONObject(json).optJSONObject(STAFF)?.opt("department") as? String ?: ""

internal fun LocalDate.hulyDate(zone: ZoneId): JSONObject {
    val start = atStartOfDay(zone)
    require(start.toLocalDate() == this)
    return JSONObject()
        .put("year", year)
        .put("month", monthValue - 1)
        .put("day", dayOfMonth)
        .put("offset", -start.offset.totalSeconds / SECONDS_PER_MINUTE)
}

private fun JSONObject.day(key: String): Long {
    val date = getJSONObject(key)
    return LocalDate.of(date.getInt("year"), date.getInt("month") + 1, date.getInt("day")).toEpochDay()
}

@Immutable
internal data class LeaveDates(
    val first: Long,
    val last: Long,
) {
    init {
        require(first <= last)
    }

    fun overlaps(other: LeaveDates): Boolean = first <= other.last && last >= other.first

    fun label(): String {
        val start = LocalDate.ofEpochDay(first).toString()
        return if (first == last) start else start + " – " + LocalDate.ofEpochDay(last)
    }
}

internal fun Record.leaveDates(): LeaveDates {
    require(type == REQUEST)
    val row = JSONObject(json)
    return LeaveDates(row.day("tzDate"), row.day("tzDueDate"))
}

private fun leaveDescription(text: String): String {
    val paragraphs = JSONArray()
    text.lines().forEach { line ->
        val parts = JSONArray()
        if (line.isNotEmpty()) parts.put(JSONObject().put("type", "text").put("text", line))
        paragraphs.put(JSONObject().put("type", "paragraph").put("content", parts))
    }
    return JSONObject().put("type", "doc").put("content", paragraphs).toString()
}

@Immutable
internal data class LeaveDraft(
    val staff: Record,
    val category: Record,
    val dates: LeaveDates,
    val text: String,
) {
    fun change(
        user: Membership,
        zone: ZoneId,
        grant: LeaveAuthority? = null,
    ): Change {
        require(!user.readOnly && user.account.isNotBlank())
        require(staff.attr("personUuid") == user.account || grant?.permits(staff, user.account) == true)
        require(staff.type == PERSON && staff.employee(user.account)?.active == true && staff.department().isNotBlank())
        require(category.type == REQUEST_TYPE && category.id.isNotBlank())
        val body =
            JSONObject()
                .put("type", category.id)
                .put("department", staff.department())
                .put("tzDate", LocalDate.ofEpochDay(dates.first).hulyDate(zone))
                .put("tzDueDate", LocalDate.ofEpochDay(dates.last).hulyDate(zone))
                .put("description", leaveDescription(text))
        val link = CollectionLink(staff.id, staff.type, "requests")
        return Change(documentId(), REQUEST, WORKSPACE, body.toString(), create = true, link = link)
    }

    suspend fun checkAvailability(fetch: suspend (Query) -> List<Record>) {
        var cursor = ""
        do {
            val filter = JSONObject().put("attachedTo", staff.id)
            if (cursor.isNotEmpty()) filter.put("_id", JSONObject().put("\$gt", cursor))
            val rows = fetch(Query(REQUEST, filter.toString(), """{"sort":{"_id":1},"limit":$WINDOW}"""))
            require(rows.none { it.attr("attachedTo") == staff.id && dates.overlaps(it.leaveDates()) })
            if (rows.size < WINDOW) break
            val last = rows.last().id
            check(last > cursor)
            cursor = last
        } while (true)
    }
}

internal suspend fun Collaboration.requestLeave(
    user: Membership,
    draft: LeaveDraft,
) {
    require(account == user.account && actor() == user.primary && !user.readOnly)
    val current = data.query(match(PERSON, "_id", draft.staff.id)).single()
    require(current.id == draft.staff.id && current.department() == draft.staff.department())
    val category = data.query(match(REQUEST_TYPE, "_id", draft.category.id)).single()
    require(category.id == draft.category.id)
    val change = draft.copy(staff = current, category = category).change(user, ZoneId.systemDefault())
    draft.checkAvailability(data::query)
    data.write(change)
}
