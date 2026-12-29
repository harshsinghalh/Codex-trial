// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.documents

import androidx.compose.runtime.Immutable
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.documentId
import io.huly.android.nativebridge.between
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONObject

internal const val ROOT = "document:ids:NoParent"
internal const val DOCUMENT = "document:class:Document"
internal const val TEAMSPACE = "document:class:Teamspace"
internal const val SNAPSHOT = "document:class:DocumentSnapshot"

@Immutable
internal data class Entry(
    val record: Record,
    val parent: String,
    val space: String,
    val rank: String,
) {
    val id: String get() = record.id
}

internal fun Record.entry(): Entry =
    with(JSONObject(json)) {
        Entry(this@entry, optString("parent", ROOT), getString("space"), optString("rank"))
    }

internal fun ancestry(
    item: Entry,
    all: PersistentList<Entry>,
): PersistentList<Entry> {
    val lookup = all.associateBy { it.id }
    val seen = mutableSetOf(item.id)
    val result = mutableListOf<Entry>()
    var parent = lookup[item.parent]
    while (parent != null && seen.add(parent.id)) {
        result.add(parent)
        parent = lookup[parent.parent]
    }
    return result.asReversed().toPersistentList()
}

internal fun canMove(
    item: Entry,
    parent: Entry,
    all: PersistentList<Entry>,
): Boolean {
    val path = ancestry(parent, all)
    return item.id != parent.id && item.space == parent.space && path.none { it.id == item.id } &&
        (path.firstOrNull() ?: parent).parent == ROOT
}

internal fun nextRank(
    items: PersistentList<Entry>,
    parent: String,
    space: String,
): String {
    val last = items.filter { it.parent == parent && it.space == space }.maxOfOrNull { it.rank }
    return between(last?.ifBlank { null }, null)
}

internal fun createDocument(
    title: String,
    space: String,
    parent: String,
    rank: String,
): Change {
    val attributes =
        JSONObject()
            .put("title", title)
            .put("parent", parent)
            .put("content", JSONObject.NULL)
            .put("rank", rank)
    listOf("attachments", "embeddings", "labels", "comments", "references").forEach { attributes.put(it, 0) }
    return Change(documentId(), DOCUMENT, space, attributes.toString(), true)
}

internal fun moveDocument(
    document: Entry,
    parent: String,
    rank: String,
): Change {
    val values = JSONObject().put("parent", parent).put("rank", rank).put("space", document.space)
    return Change(document.id, DOCUMENT, document.space, values.toString())
}
