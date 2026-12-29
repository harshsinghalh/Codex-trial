// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import androidx.compose.runtime.Immutable
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.TextEdit
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONArray
import org.json.JSONObject

const val CONTENT = "content"
val Record.editorField: String get() = if (type == "tracker:class:Issue") "description" else CONTENT
val Record.blobKey: String get() = "$id%$editorField"

@Immutable
data class Selection(
    val block: String,
    val anchor: Int,
    val head: Int,
)

@Immutable
data class Peer(
    val client: String,
    val clock: Long,
    val name: String,
    val selection: Selection,
)

@Immutable
data class ConsumedCommand(
    val block: String,
    val input: String,
    val head: Long,
)

@Immutable
data class EditorFrame(
    val document: String,
    val root: Block? = null,
    val head: Long = 0,
    val confirmed: Long = 0,
    val connected: Boolean = false,
    val writable: Boolean = true,
    val peers: PersistentList<Peer> = persistentListOf(),
    val problem: String? = null,
    val consumed: ConsumedCommand? = null,
)

sealed interface EditorAction {
    data class Replace(
        val block: String,
        val before: String,
        val after: String,
    ) : EditorAction

    data class Mark(
        val selection: Selection,
        val name: String,
        val enabled: Boolean,
    ) : EditorAction

    data class Cursor(
        val selection: Selection,
    ) : EditorAction

    data class Structure(
        val command: String,
        val target: String? = null,
        val clear: Replace? = null,
        val document: String? = null,
    ) : EditorAction
}

internal fun EditorAction.commit(
    engine: Engine,
    key: String,
    frame: EditorFrame,
) {
    val root = requireNotNull(frame.root)
    val head = frame.head
    val field = key.substringAfterLast('%')
    when (this) {
        is EditorAction.Replace -> {
            val current = root.editable(block)
            if (current.text != before) throw BridgeException.Conflict()
            val delta = replacement(before, after)
            val edit = TextEdit(current.path, delta.start.toUInt(), delta.end.toUInt(), delta.value)
            engine.editText(key, head, field, edit)
        }
        is EditorAction.Mark -> {
            val text = root.editable(selection.block)
            val from = minOf(selection.anchor, selection.head)
            val to = maxOf(selection.anchor, selection.head)
            engine.formatText(key, head, field, TextEdit(text.path, from.toUInt(), to.toUInt(), name), enabled)
        }
        is EditorAction.Structure -> engine.editStructure(key, head, field, resolve(root))
        is EditorAction.Cursor -> error("Cursor updates are ephemeral")
    }
}

internal fun Block.editable(key: String): Block {
    val node = find(key) ?: throw BridgeException.Conflict()
    return when {
        node.kind == "text" || node.emptyLine -> node
        node.children.size == 1 && node.children.first().kind == "text" -> node.children.first()
        else -> throw BridgeException.Conflict()
    }
}

// Resolve the insertion point against the newest frame after any remote edits.
internal fun EditorAction.Structure.resolve(root: Block): String {
    val cmd = JSONObject(command)
    val source = clear
    if (source != null) {
        require(source.block == target && source.after.isEmpty() && cmd.getString("op") == "insert")
        cmd.put("consume", source.before)
    }
    target?.let { key ->
        val node = root.resolveTarget(key, source)
        cmd.put("path", JSONArray().apply { node.path.forEach { part -> put(part.toInt()) } })
        if (cmd.getString("op") == "insert") {
            val index = node.path.firstOrNull() ?: throw BridgeException.Conflict()
            cmd.put("index", index.toInt() + 1)
        }
    }
    return cmd.toString()
}

private fun Block.resolveTarget(
    key: String,
    source: EditorAction.Replace?,
): Block {
    val node = if (source == null) find(key) else editable(key).takeIf { it.text == source.before }
    return node ?: throw BridgeException.Conflict()
}
