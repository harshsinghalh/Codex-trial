// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import io.huly.android.core.enginebridge.Record
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private val inline = Regex("""(\*\*[^*]+\*\*|_[^_]+_|`[^`]+`|[@#]\[[^\]]+])""")
private const val DEPTH_LIMIT = 50

internal fun Record.token(): String = (if (type == CHANNEL) "#" else "@") + "[" + title + "]"

internal fun composeMessage(
    text: String,
    references: List<Record>,
): String {
    val blocks = JSONArray()
    for (line in text.lines()) {
        val content = JSONArray()
        var start = 0
        inline.findAll(line).forEach { match ->
            if (match.range.first > start) content.put(plain(line.substring(start, match.range.first)))
            content.put(inlineNode(match.value, references))
            start = match.range.last + 1
        }
        if (start < line.length) content.put(plain(line.substring(start)))
        blocks.put(JSONObject().put("type", "paragraph").put("content", content))
    }
    return JSONObject().put("type", "doc").put("content", blocks).toString()
}

private fun plain(value: String) = JSONObject().put("type", "text").put("text", value)

private fun inlineNode(
    token: String,
    references: List<Record>,
): JSONObject {
    val ref = references.firstOrNull { it.token() == token }
    if (ref != null) {
        val attrs = JSONObject().put("id", ref.id).put("objectclass", ref.type).put("label", ref.title)
        return JSONObject().put("type", "reference").put("attrs", attrs)
    }
    return styled(token)
}

private fun styled(token: String): JSONObject {
    val mark =
        when (token.first()) {
            '*' -> "bold"
            '_' -> "italic"
            '`' -> "code"
            else -> return plain(token)
        }
    val trim = if (mark == "bold") 2 else 1
    return plain(
        token.substring(trim, token.length - trim),
    ).put("marks", JSONArray().put(JSONObject().put("type", mark)))
}

fun messageText(raw: String): String =
    try {
        nodeText(JSONObject(raw), 0)
    } catch (_: JSONException) {
        raw
    }

private fun nodeText(
    value: JSONObject,
    depth: Int,
): String {
    if (depth > DEPTH_LIMIT) return "…"
    return when (value.optString("type")) {
        "text" -> value.optString("text")
        "reference" -> {
            val attrs = value.getJSONObject("attrs")
            (if (attrs.optString("objectclass") == CHANNEL) "#" else "@") + attrs.optString("label")
        }
        "hardBreak" -> "\n"
        else -> {
            val content = value.optJSONArray("content") ?: JSONArray()
            val delimiter = if (value.optString("type") == "doc") "\n" else ""
            (0 until content.length()).joinToString(delimiter) { nodeText(content.getJSONObject(it), depth + 1) }
        }
    }
}
