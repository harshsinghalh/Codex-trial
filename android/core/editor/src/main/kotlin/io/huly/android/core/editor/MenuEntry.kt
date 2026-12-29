// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.runtime.Immutable
import io.huly.android.core.enginebridge.EditorAction
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.PersistentList
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

typealias EditorWatch = (Query) -> Flow<PersistentList<Record>>

@Immutable
internal sealed interface MenuEntry {
    val title: String
    val group: Int get() = R.string.editor_blocks

    fun matches(
        query: String,
        translated: String = title,
    ): Boolean {
        val label = translated.lowercase()
        var from = 0
        for (char in query.lowercase().trim()) {
            from = label.indexOf(char, from) + 1
            if (from == 0) return false
        }
        return true
    }
}

@Immutable
internal data class InsertPoint(
    val block: String?,
    val after: Int?,
    val text: String?,
) {
    fun attach(action: EditorAction.Structure): EditorAction.Structure {
        val clear = text?.let { EditorAction.Replace(requireNotNull(block), it, "") }
        return action.copy(target = block, clear = clear)
    }
}

@Immutable
internal data class PickRequest(
    val kind: Resource,
    val point: InsertPoint,
)

internal const val PAGE_SIZE = 30

internal enum class Resource(
    override val title: String,
    val type: String,
    val field: String,
    val media: Boolean = false,
) : MenuEntry {
    Image("Drive image", "drive:class:FileVersion", "title", true),
    Attachment("Attached image", "attachment:class:Attachment", "name", true),
    Person("Mention a person", "contact:class:Person", "name"),
    Issue("Link an issue", "tracker:class:Issue", "title"),
    Document("Link a document", "document:class:Document", "title"),
    ;

    override val group: Int get() = if (media) R.string.editor_media else R.string.editor_entities

    fun query(
        term: String,
        limit: Int,
    ): Query {
        val filter = JSONObject()
        if (media) filter.put("type", JSONObject().put("\$like", "image/%"))
        if (term.isNotBlank()) {
            val pattern = JSONObject().put("\$like", "%" + term.trim() + "%")
            if (this == Issue) {
                val keys =
                    JSONArray()
                        .put(
                            JSONObject().put(field, pattern),
                        ).put(JSONObject().put("identifier", pattern))
                filter.put("\$or", keys)
            } else {
                filter.put(field, pattern)
            }
        }
        val sort = JSONObject().put("modifiedOn", -1).put("_id", 1)
        val options = JSONObject().put("limit", limit + 1).put("sort", sort)
        return Query(type, filter.toString(), options.toString())
    }

    fun item(record: Record): ResourceItem? {
        if (record.type != type || record.id.isBlank()) return null
        val body = JSONObject(record.json)
        val title = (body.opt(field) as? String)?.trim().orEmpty()
        val subtitle =
            when (this) {
                Issue -> body.opt("identifier") as? String
                Image -> body.optInt("version").takeIf { it > 0 }?.toString()
                else -> null
            }
        val file = if (media) body.imageFile() else null
        return if (title.isBlank() ||
            (media && file == null)
        ) {
            null
        } else {
            ResourceItem(record.id, type, title, subtitle, file)
        }
    }
}

private fun JSONObject.imageFile(): String? {
    val mime = (opt("type") as? String)?.substringBefore(';')?.lowercase()
    if (mime !in setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/bmp", "image/heif", "image/avif")) {
        return null
    }
    return (opt("file") as? String)?.takeIf { it.isNotBlank() }
}

@Immutable
internal data class ResourceItem(
    val id: String,
    val type: String,
    val title: String,
    val subtitle: String?,
    val file: String?,
) {
    fun insertion(point: InsertPoint): EditorAction.Structure {
        val command = JSONObject().put("op", "insert")
        if (file != null) {
            command.put("type", "image").put("file-id", file).put("text", title)
        } else {
            command
                .put("type", "reference")
                .put("id", id)
                .put("objectclass", type)
                .put("label", subtitle?.takeIf { it.isNotBlank() } ?: title)
        }
        point.after?.let { command.put("index", it + 1) }
        return point.attach(EditorAction.Structure(command.toString()))
    }
}
