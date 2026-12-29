// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.runtime.Immutable
import io.huly.android.core.enginebridge.Block
import io.huly.android.core.enginebridge.ConsumedCommand
import io.huly.android.core.enginebridge.EditorAction
import io.huly.android.core.enginebridge.Peer
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Selection
import kotlinx.collections.immutable.PersistentList
import org.json.JSONObject

@Immutable
internal class Controls(
    val writable: Boolean,
    val peers: PersistentList<Peer>,
    val selection: Selection?,
    val active: Block?,
    val submit: (EditorAction) -> Unit,
    val select: (Selection) -> Unit,
    val open: (Query) -> Unit,
    val book: LinkBook,
    val watch: EditorWatch?,
    val pick: (PickRequest) -> Unit,
    val consumed: ConsumedCommand?,
    val highlights: HighlightCache,
    val clock: Long,
) {
    fun choose(
        entry: MenuEntry,
        source: Block?,
        text: String? = null,
    ) {
        if (!writable) return
        val point = InsertPoint(source?.id, source?.path?.firstOrNull()?.toInt(), text)
        when (entry) {
            is Command -> submit(point.attach(entry.newBlock(point.after)))
            is Resource -> pick(PickRequest(entry, point))
        }
    }

    fun toggle(name: String): Boolean {
        val range = selection?.takeIf { writable && it.head != it.anchor } ?: return false
        val from = minOf(range.head, range.anchor)
        val to = maxOf(range.head, range.anchor)
        val set = active?.marks?.none { it.name == name && it.start <= from && it.end >= to } ?: true
        submit(EditorAction.Mark(range, name, set))
        return true
    }

    fun action(
        node: Block,
        op: String,
        attribute: String? = null,
        value: Any? = null,
    ) {
        val cmd = JSONObject().put("op", op)
        if (attribute != null) cmd.put(attribute, value)
        submit(EditorAction.Structure(cmd.toString(), node.id))
    }
}

internal enum class Command(
    override val title: String,
    val type: String,
    val level: Int = 0,
) : MenuEntry {
    Paragraph("Paragraph", "paragraph"),
    H1("Heading 1", "heading", 1),
    H2("Heading 2", "heading", 2),
    H3("Heading 3", "heading", 3),
    Code("Code block", "codeBlock"),
    Quote("Quote", "blockquote"),
    Tasks("Task list", "taskList"),
    Todo("To-do list", "todoList"),
    Bullets("Bullet list", "bulletList"),
    Numbers("Numbered list", "orderedList"),
    Divider("Divider", "horizontalRule"),
    Table("Table", "table"),
    ;

    fun newBlock(after: Int?): EditorAction.Structure {
        val cmd = JSONObject().put("op", "insert").put("type", type)
        if (level > 0) cmd.put("level", level)
        if (after != null) cmd.put("index", after + 1)
        return EditorAction.Structure(cmd.toString())
    }
}
