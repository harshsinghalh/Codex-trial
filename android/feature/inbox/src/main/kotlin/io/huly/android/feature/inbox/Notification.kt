// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.inbox

import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.match
import io.huly.android.core.enginebridge.patch
import org.json.JSONObject

private const val MENTION = "notification:class:MentionInboxNotification"

internal enum class Scope { All, Unread, Mentions, Archived, Snoozed }

internal enum class Decision(
    val title: String,
) {
    Read("Read"),
    Unread("Unread"),
    Archive("Archive"),
    Restore("Restore"),
    Snooze("Snooze 1h"),
    Wake("Unsnooze"),
}

internal data class Notice(
    val row: Record,
    val viewed: Boolean,
    val archived: Boolean,
    val target: Query?,
    val label: String,
    val domain: String,
) {
    fun visible(
        scope: Scope,
        sleeping: Boolean,
    ): Boolean =
        when {
            scope == Scope.Archived -> archived
            scope == Scope.Snoozed -> sleeping && !archived
            sleeping || archived -> false
            scope == Scope.Mentions -> row.type == MENTION
            scope == Scope.Unread -> !viewed
            else -> true
        }

    fun change(decision: Decision): Change {
        val fields =
            when (decision) {
                Decision.Archive -> JSONObject().put("isViewed", true).put("archived", true)
                Decision.Restore -> JSONObject().put("archived", false)
                Decision.Read, Decision.Unread -> JSONObject().put("isViewed", decision == Decision.Read)
                else -> error("Snooze stays local")
            }
        return row.patch(fields)
    }
}

fun Record.notificationTarget(account: String): Query? {
    require(account.isNotBlank() && JSONObject(json).optString("user") == account)
    return notice().target
}

internal fun Record.notice(): Notice {
    val obj = JSONObject(json)
    val cls = obj.optString("objectClass")
    val key = obj.optString("objectId")
    val target = if (cls.isNotBlank() && key.isNotBlank()) match(cls, "_id", key) else null
    val params = obj.optJSONObject("intlParams")
    val heading =
        listOf("docTitle", "title", "objectTitle", "message", "senderName").firstNotNullOfOrNull {
            params?.opt(it) as? String
        }
    val fallback = type.substringAfterLast(':').removeSuffix("InboxNotification").ifEmpty { "Notification" }
    val label = heading ?: title.takeUnless { it == id || it.contains(":string:") } ?: fallback
    return Notice(this, obj.optBoolean("isViewed"), obj.optBoolean("archived"), target, label, cls.substringBefore(':'))
}
