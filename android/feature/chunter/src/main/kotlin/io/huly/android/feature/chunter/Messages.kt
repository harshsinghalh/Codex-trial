// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.CollectionLink
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.documentId
import org.json.JSONArray
import org.json.JSONObject

internal const val CHAT = "chunter:class:ChatMessage"
internal const val THREAD = "chunter:class:ThreadMessage"
internal const val CHANNEL = "chunter:class:Channel"
internal const val DIRECT = "chunter:class:DirectMessage"
internal const val PERSON = "contact:class:Person"
internal const val REACTION = "activity:class:Reaction"
internal const val SAVED = "activity:class:SavedMessage"
internal const val ATTACHMENT = "attachment:class:Attachment"
internal const val SPACE = "core:space:Space"
internal const val PERSONAL = "core:space:Workspace"

internal fun Record.conversation(limit: Int = CHAT_PAGE): Query {
    val kind = if (type == CHAT || type == THREAD) THREAD else CHAT
    return Query(kind, JSONObject().put("attachedTo", id).toString(), """{"sort":{"createdOn":-1},"limit":$limit}""")
}

internal fun Record.message(
    markup: String,
    hasAudio: Boolean,
): Change {
    val body = JSONObject().put("message", markup).put("attachments", if (hasAudio) 1 else 0)
    val replies = type == CHAT || type == THREAD
    val room = type == CHANNEL || type == DIRECT
    if (replies) {
        body.put("objectId", attr("objectId").ifEmpty { attr("attachedTo") })
        body.put("objectClass", attr("objectClass").ifEmpty { attr("attachedToClass") })
    }
    val collection =
        when {
            replies -> "replies"
            room -> "messages"
            else -> "comments"
        }
    val link = CollectionLink(id, type, collection)
    return Change(
        documentId(),
        if (replies) THREAD else CHAT,
        if (room) id else attr("space"),
        body.toString(),
        true,
        link,
    )
}

internal fun Change.audioAttachment(
    key: String,
    size: Int,
): Change {
    val meta =
        JSONObject()
            .put("name", "Voice note.m4a")
            .put("file", key)
            .put("size", size)
            .put("type", "audio/mp4")
            .put("lastModified", System.currentTimeMillis())
    return Change(documentId(), ATTACHMENT, space, meta.toString(), true, CollectionLink(id, type, "attachments"))
}

internal fun Record.remove(): Change = Change(id, type, attr("space"), "{}", remove = true)

internal fun Record.react(
    emoji: String,
    person: String,
): Change {
    val attrs = JSONObject().put("emoji", emoji).put("createBy", person)
    return Change(documentId(), REACTION, attr("space"), attrs.toString(), true, CollectionLink(id, type, "reactions"))
}

internal fun Record.saveLater(): Change =
    Change(documentId(), SAVED, PERSONAL, JSONObject().put("attachedTo", id).toString(), true)

internal fun chatSpace(
    account: String,
    name: String,
    privateRoom: Boolean,
    other: String?,
): Change {
    val members = JSONArray().put(account)
    val body =
        JSONObject()
            .put("name", name)
            .put("description", "")
            .put("archived", false)
            .put("private", privateRoom || other != null)
            .put("members", members)
    if (other == null) {
        require(name.isNotBlank())
        body.put("owners", JSONArray().put(account)).put("topic", "").put("autoJoin", false)
    } else {
        require(other.isNotBlank() && other != account)
        members.put(other)
    }
    return Change(documentId(), if (other == null) CHANNEL else DIRECT, SPACE, body.toString(), true)
}

internal fun Record.members(): Set<String> {
    val members = JSONObject(json).optJSONArray("members") ?: JSONArray()
    return (0 until members.length()).map { members.getString(it) }.toSet()
}

fun Record.sharedMessage(
    text: String,
    attachmentCount: Int,
): Change {
    require(text.isNotBlank() || attachmentCount > 0)
    val draft = message(composeMessage(text, emptyList()), attachmentCount > 0)
    val payload = JSONObject(draft.body).put("attachments", attachmentCount)
    return draft.copy(body = payload.toString())
}
