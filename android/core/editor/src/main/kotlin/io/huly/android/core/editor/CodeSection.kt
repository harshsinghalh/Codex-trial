// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.codeBlock
import io.huly.android.core.enginebridge.Block

@Composable
internal fun CodeSection(
    node: Block,
    editor: Controls,
) {
    var language by remember { mutableStateOf(false) }
    val system = LocalContext.current
    val colors = LocalHulyColors.current
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.background(colors.surface2, shape).border(0.5.dp, colors.borderStrong, shape).padding(8.dp)) {
        Row {
            TextButton(onClick = { language = true }, enabled = editor.writable) {
                Text(node.attr("language").ifBlank { stringResource(R.string.editor_plain) })
            }
            DropdownMenu(expanded = language, onDismissRequest = { language = false }) {
                listOf("plaintext", "kotlin", "rust", "javascript", "python", "sql", "json").forEach {
                    DropdownMenuItem(text = { Text(it) }, onClick = {
                        editor.action(node, "language", "language", it)
                        language = false
                    })
                }
            }
            TextButton(onClick = {
                val raw = node.children.joinToString("") { it.text }
                system.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Code", raw))
            }) { Text(stringResource(R.string.editor_copy)) }
        }
        Column(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = 240.dp)) {
            val style = codeBlock.copy(color = colors.textPrimary)
            val lines = node.children.filter { it.kind == "text" }
            if (node.emptyLine || lines.size == 1) {
                RichLine(lines.firstOrNull() ?: node, style, editor, code = true, host = node.id)
            } else {
                lines.forEach { RichLine(it, style, editor, code = true) }
            }
        }
    }
}
