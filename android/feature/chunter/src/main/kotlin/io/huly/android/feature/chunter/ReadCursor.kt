// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.patch
import org.json.JSONArray
import org.json.JSONObject

internal const val CONTEXT = "notification:class:DocNotifyContext"
internal const val NOTICE = "notification:class:InboxNotification"
internal const val ACTIVITY = "notification:class:ActivityInboxNotification"
internal const val MENTION = "notification:class:MentionInboxNotification"
internal const val CHAT_PAGE = 200
private const val BATCH = 511

internal fun contexts(
    room: String,
    user: String,
): Query {
    val fields = JSONObject().put("objectId", room).put("user", user)
    return Query(CONTEXT, fields.toString(), """{"limit":1}""")
}

internal fun Record.unread(earliest: Boolean): Query {
    val fields = JSONObject().put("user", attr("user")).put("docNotifyContext", id).put("isViewed", false)
    val options = JSONObject().put("sort", JSONObject().put("createdOn", 1))
    if (earliest) {
        fields.put("_class", JSONObject().put("\$in", JSONArray(listOf(MENTION, ACTIVITY))))
        options.put("limit", 1)
    }
    return Query(NOTICE, fields.toString(), options.toString())
}

internal fun Record.time(field: String): Long? = JSONObject(json).optLong(field, -1L).takeIf { it >= 0L }

internal data class ReadCursor(
    val room: String,
    val context: Record,
    val user: Membership,
    val firstAlert: Record?,
) {
    init {
        require(context.type == CONTEXT && context.attr("user") == user.account && context.attr("objectId") == room)
        require(firstAlert == null || belongs(firstAlert))
    }

    private fun belongs(item: Record) =
        item.attr("user") == user.account && item.attr("docNotifyContext") == context.id &&
            !JSONObject(item.json).optBoolean("isViewed", true)

    val since = listOfNotNull(context.time("lastViewedTimestamp"), firstAlert?.time("createdOn")).minOrNull()

    fun firstUnread(messages: List<Record>): Int {
        val boundary = since ?: return -1
        return messages.indexOfLast { item ->
            item.attr("attachedTo") == room && item.attr("createdBy") !in user.identities &&
                (item.time("createdOn") ?: 0) > boundary
        }
    }

    fun markRead(
        alerts: List<Record>,
        now: Long,
    ): List<List<Change>> {
        require(!user.readOnly && alerts.all(::belongs))
        val changes = alerts.distinctBy { it.id }.map { it.patch(JSONObject().put("isViewed", true)) }
        val cursor = maxOf(now, context.time("lastViewedTimestamp") ?: 0L)
        val advance = context.patch(JSONObject().put("lastViewedTimestamp", cursor))
        return changes.chunked(BATCH).ifEmpty { listOf(emptyList()) }.let { batches ->
            batches.dropLast(1) + listOf(batches.last() + advance)
        }
    }
}
