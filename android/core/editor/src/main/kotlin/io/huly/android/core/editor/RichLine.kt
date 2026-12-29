// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.enginebridge.Block
import io.huly.android.core.enginebridge.EditorAction
import io.huly.android.core.enginebridge.Selection
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun RichLine(
    node: Block,
    style: TextStyle,
    editor: Controls,
    code: Boolean = false,
    host: String = node.id,
) {
    val colors = LocalHulyColors.current
    val state = remember(host) { TextFieldState(node.text) }
    val pending = remember(host) { mutableStateOf<String?>(null) }
    var focused by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val peers = editor.peers.filter { it.selection.block == node.id }.toPersistentList()
    val rich by produceState<AnnotatedString?>(null, node, colors, code, editor.highlights) {
        value = withContext(Dispatchers.Default) { editor.highlights.render(node, editor.clock, colors, code) }
    }
    SyncText(node, host, editor, state, pending)
    LaunchedEffect(focused, node.id) {
        if (focused) {
            snapshotFlow { state.selection }.collect {
                editor.select(Selection(node.id, it.start, it.end))
            }
        }
    }
    val input = if (focused && !code && editor.writable) state.text.toString() else ""
    val labels = if (input.startsWith("/")) menuLabels() else null
    val menu =
        remember(input, editor.watch != null, labels) {
            if (labels != null &&
                !input.contains('\n')
            ) {
                CommandMenu(input.drop(1), editor.watch != null, labels)
            } else {
                null
            }
        }
    val choose: (MenuEntry) -> Unit = { editor.choose(it, node, input) }
    Box {
        TextInput(
            state,
            style,
            Modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp)
                .testTag("block-${node.id}")
                .onFocusChanged { focused = it.isFocused }
                .highlights(layout, peers)
                .onPreviewKeyEvent { menu?.handle(it, choose) == true }
                .markKeys(editor),
            annotated = rich,
            editable = editor.writable,
            change = { before, after ->
                pending.value = after
                editor.submit(EditorAction.Replace(node.id, before, after))
            },
            layout = { layout = it },
        )
        layout?.let { geometry -> peers.forEach { key(it.client) { Caret(it, geometry) } } }
        if (menu != null) SlashMenu(menu, focusable = false, choose = choose)
    }
}

private fun Modifier.markKeys(editor: Controls): Modifier =
    onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && (it.isCtrlPressed || it.isMetaPressed)) {
            when (it.key) {
                Key.B -> editor.toggle("bold")
                Key.I -> editor.toggle("italic")
                Key.U -> editor.toggle("underline")
                else -> false
            }
        } else {
            false
        }
    }

@Composable
private fun SyncText(
    node: Block,
    host: String,
    editor: Controls,
    state: TextFieldState,
    pending: MutableState<String?>,
) {
    val receipt = editor.consumed
    var seen by remember(host) { mutableLongStateOf(receipt?.head ?: -1L) }
    LaunchedEffect(node.id, node.text, receipt) {
        if (receipt != null && receipt.head != seen) {
            seen = receipt.head
            if (receipt.block == node.id || receipt.block == host) {
                if (pending.value == receipt.input) pending.value = null
            }
        }
        if (pending.value == node.text) pending.value = null
        if (pending.value == null && node.text != state.text.toString()) {
            state.edit {
                val caret = selection.end.coerceAtMost(node.text.length)
                replace(0, length, node.text)
                selection = TextRange(caret)
            }
        }
    }
}
