// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import io.huly.android.core.enginebridge.Query
import io.huly.android.core.security.scope
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

private val noticePattern = Regex("[a-zA-Z0-9_.:~-]{1,128}")
private val replyTargets =
    setOf(
        "chunter:class:ChatMessage",
        "chunter:class:ThreadMessage",
        "chunter:class:Channel",
        "chunter:class:DirectMessage",
        "tracker:class:Issue",
    )
private const val HISTORY = 64
private const val TITLE_LIMIT = 128
private const val BODY_LIMIT = 640
internal const val PAYLOAD_LIMIT = 4096

internal data class InboxAlert(
    val id: String,
    val title: String,
    val body: String,
    val canReply: Boolean,
)

internal fun validNotice(id: String): Boolean = noticePattern.matches(id) && id != "." && id != ".."

internal fun alertQuery(
    account: String,
    notice: String?,
): Query {
    val filter =
        JSONObject()
            .put("user", account)
            .put("isViewed", false)
            .put("archived", JSONObject().put("\$ne", true))
    if (notice != null) filter.put("_id", notice)
    return Query("notification:class:InboxNotification", filter.toString(), """{"sort":{"modifiedOn":-1},"limit":1}""")
}

private fun JSONObject?.label(vararg names: String): String? =
    names.firstNotNullOfOrNull {
        (this?.opt(it) as? String)?.trim()?.takeIf { value -> value.isNotEmpty() && !value.contains(":string:") }
    }

internal fun eligibleAlert(
    raw: String,
    account: String,
    expected: String?,
): InboxAlert? {
    val rows =
        when (val result = JSONTokener(raw).nextValue()) {
            is JSONArray -> result
            is JSONObject -> result.optJSONArray("value")
            else -> null
        }
    val row = rows?.optJSONObject(0) ?: return null
    val id = row.optString("_id")
    val mine = account.isNotBlank() && account == row.opt("user")
    val unread = row.opt("isViewed") == false && !row.optBoolean("archived")
    val match = validNotice(id) && (expected == null || expected == id)
    val params = row.optJSONObject("intlParams")
    return if (mine && unread && match) {
        InboxAlert(
            id,
            (params.label("title", "docTitle", "senderName") ?: "Huly").take(TITLE_LIMIT),
            (params.label("body", "message", "objectTitle") ?: "New inbox notification").take(BODY_LIMIT),
            row.optString("objectClass") in replyTargets,
        )
    } else {
        null
    }
}

internal fun recentAlerts(
    recent: List<String>,
    id: String,
): List<String> = (listOf(scope(id)) + recent).distinct().take(HISTORY)

internal fun snoozed(
    draft: String?,
    id: String,
    now: Long,
): Boolean = draft != null && JSONObject(draft).optLong(id) > now
