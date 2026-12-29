// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.documents

import io.huly.android.core.enginebridge.Block

private const val MAX_LEVEL = 3

private fun Block.heading(): String = "#".repeat(attr("level").toIntOrNull()?.coerceIn(1, MAX_LEVEL) ?: 1)

internal fun Block.markdown(): String {
    val body by lazy { children.joinToString("") { it.markdown() } }
    return when (kind) {
        "text" -> inline()
        "image" -> "![${attr("alt")}](${attr("file-id")})"
        "reference", "mention" -> "@${attr("label")}"
        "hardBreak" -> "  \n"
        "horizontalRule" -> "\n---\n\n"
        "paragraph" -> "$body\n\n"
        "heading" -> heading() + " $body\n\n"
        "codeBlock" -> "```${attr("language")}\n${children.joinToString("") { it.text }}\n```\n\n"
        "blockquote", "callout" -> body.trimEnd().prependIndent("> ") + "\n\n"
        "orderedList", "bulletList", "taskList", "todoList" -> listMarkdown()
        "doc", "listItem", "taskItem", "todoItem", "tableCell", "tableHeader" -> body
        else -> complexBlock()
    }
}

private fun Block.complexBlock(): String =
    when (kind) {
        "table" -> tableMarkdown()
        "tableRow" -> children.joinToString(" | ", "| ", " |") { it.markdown().trim().replace("|", "\\|") }
        else -> "\n```json\n$raw\n```\n\n"
    }

private fun Block.listMarkdown(): String =
    children
        .mapIndexed { index, item ->
            val start = attr("start").toIntOrNull() ?: 1
            val prefix =
                when (kind) {
                    "orderedList" -> "${start + index}. "
                    "bulletList" -> "- "
                    else -> if (item.attr("checked") == "true") "- [x] " else "- [ ] "
                }
            prefix + item.markdown().trimEnd().replace("\n", "\n  ")
        }.joinToString("\n", postfix = "\n\n")

private fun Block.tableMarkdown(): String {
    val first = children.firstOrNull() ?: return ""
    val separator = first.children.joinToString(" | ", "| ", " |") { "---" }
    return first.markdown() + "\n$separator\n" + children.drop(1).joinToString("\n") { it.markdown() } + "\n\n"
}

private fun Block.inline(): String {
    val boundaries = (marks.flatMap { listOf(it.start, it.end) } + listOf(0, text.length)).distinct().sorted()
    val decorators = mapOf("bold" to "**", "italic" to "*", "strike" to "~~", "code" to "`")
    return boundaries.zipWithNext().joinToString("") { (from, to) ->
        val active = marks.filter { it.start <= from && it.end >= to }.mapNotNull { decorators[it.name] }
        active.joinToString("") + text.substring(from, to) + active.asReversed().joinToString("")
    }
}
