// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class Span(
    val start: Int,
    val end: Int,
    val name: String,
    val attributes: String,
)

@Immutable
data class Block(
    val id: String,
    val kind: String,
    val path: PersistentList<UInt>,
    val attributes: String,
    val text: String,
    val marks: PersistentList<Span>,
    val children: PersistentList<Block>,
    val raw: String,
) {
    fun find(key: String): Block? = if (id == key) this else children.firstNotNullOfOrNull { it.find(key) }

    fun attr(key: String): String = JSONObject(attributes).optString(key)

    val emptyLine: Boolean get() = children.isEmpty() && kind in setOf("heading", "paragraph", "codeBlock")
}

fun markup(raw: String): Block = parseNode(JSONObject(raw), persistentListOf())

private fun parseNode(
    node: JSONObject,
    path: PersistentList<UInt>,
): Block {
    val parts = node.optJSONArray("content") ?: JSONArray()
    val children = persistentListOf<Block>().builder()
    var index = 0
    while (index < parts.length()) {
        val item = parts.getJSONObject(index)
        val next = path.add(children.size.toUInt())
        if (item.optString("type") == "text") {
            val runs = JSONArray()
            val key = item.required("key")
            while (index < parts.length() && parts.getJSONObject(index).optString("key") == key) {
                runs.put(parts.getJSONObject(index++))
            }
            children.add(parseRuns(key, runs, next))
        } else {
            children.add(parseNode(item, next))
            index++
        }
    }
    return Block(
        node.optString("key", "root"),
        node.required("type"),
        path,
        node.optJSONObject("attrs")?.toString() ?: "{}",
        "",
        persistentListOf(),
        children.build(),
        node.toString(),
    )
}

private fun parseRuns(
    key: String,
    parts: JSONArray,
    path: PersistentList<UInt>,
): Block {
    val text = StringBuilder()
    val styles = mutableListOf<Span>()
    for (index in 0 until parts.length()) {
        val item = parts.getJSONObject(index)
        if (item.optString("type") != "text") {
            return Block(
                key,
                "unsupportedText",
                path,
                "{}",
                "",
                persistentListOf(),
                persistentListOf(),
                parts.toString(),
            )
        }
        val start = text.length
        text.append(item.getString("text"))
        val marks = item.optJSONArray("marks") ?: continue
        for (n in 0 until marks.length()) {
            val mark = marks.getJSONObject(n)
            styles += Span(start, text.length, mark.required("type"), mark.optJSONObject("attrs")?.toString() ?: "{}")
        }
    }
    return Block(
        key,
        "text",
        path,
        "{}",
        text.toString(),
        styles.toPersistentList(),
        persistentListOf(),
        parts.toString(),
    )
}

data class Replacement(
    val start: Int,
    val end: Int,
    val value: String,
)

// Kotlin String and Yrs use UTF-16. Never split the common high surrogate of two different emoji.
fun replacement(
    before: String,
    after: String,
): Replacement {
    val start = before.commonPrefixWith(after).length
    val suffix = before.substring(start).commonSuffixWith(after.substring(start)).length
    return Replacement(start, before.length - suffix, after.substring(start, after.length - suffix))
}
