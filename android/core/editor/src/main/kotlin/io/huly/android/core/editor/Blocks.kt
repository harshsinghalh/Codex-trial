// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.huly.android.core.designsystem.HulyMotion
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.hulyFocusRing
import io.huly.android.core.designsystem.legible
import io.huly.android.core.enginebridge.Block

private val LocalChecked = compositionLocalOf { false }
private val LocalQuote = compositionLocalOf { false }

internal typealias RenderImage = @Composable (String, String) -> Unit

@Composable
internal fun RenderBlock(
    node: Block,
    editor: Controls,
    image: RenderImage,
) {
    when (node.kind) {
        "paragraph", "heading" -> Prose(node, editor, image)
        "codeBlock" -> CodeSection(node, editor)
        "blockquote", "callout" -> Quote(node, editor, image)
        "taskList", "todoList", "orderedList", "bulletList" -> Outline(node, editor, image)
        "table" -> Grid(node, editor, image)
        "horizontalRule" -> HorizontalDivider(Modifier.padding(vertical = 8.dp))
        "image" -> image(node.attr("file-id"), node.attr("alt"))
        "reference", "mention" -> Entity(node, editor)
        "hardBreak" -> Text("\n")
        else -> UnsupportedNode(node)
    }
}

@Composable
private fun Prose(
    node: Block,
    editor: Controls,
    image: RenderImage,
) {
    val level = if (node.kind == "heading") node.attr("level").toIntOrNull() else null
    val body = paragraphStyle(proseStyle(level))
    val spacing =
        when (level) {
            1 -> Modifier.padding(top = 24.dp, bottom = 8.dp)
            2 -> Modifier.padding(top = 20.dp, bottom = 6.dp)
            3 -> Modifier.padding(top = 14.dp, bottom = 4.dp)
            else -> Modifier
        }
    Column(Modifier.fillMaxWidth().then(spacing)) {
        // The first keystroke creates a Y.XmlText child. Keep the same IME host.
        val line = node.children.singleOrNull()?.takeIf { it.kind == "text" }
        if (node.emptyLine || line != null) {
            RichLine(line ?: node, body, editor, host = node.id)
        } else {
            node.children.forEach { child ->
                key(child.id) {
                    if (child.kind == "text") {
                        RichLine(child, body, editor)
                    } else {
                        RenderBlock(child, editor, image)
                    }
                }
            }
        }
    }
}

@Composable
private fun proseStyle(level: Int?): TextStyle =
    when (level) {
        1 ->
            MaterialTheme.typography.titleLarge.copy(
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
            )
        2 ->
            MaterialTheme.typography.titleLarge.copy(
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold,
            )
        3 ->
            MaterialTheme.typography.titleMedium.copy(
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
        else -> MaterialTheme.typography.bodyLarge
    }

@Composable
private fun paragraphStyle(base: TextStyle): TextStyle {
    val palette = LocalHulyColors.current
    val tint =
        when {
            LocalChecked.current -> remember(palette) { palette.textMuted.legible(palette.surface1) }
            LocalQuote.current -> palette.textSecondary
            else -> palette.textPrimary
        }
    val color by animateColorAsState(tint, HulyMotion.snap(), label = "Task state")
    return base.copy(
        color = color,
        fontStyle = if (LocalQuote.current) FontStyle.Italic else base.fontStyle,
        textDecoration = if (LocalChecked.current) TextDecoration.LineThrough else base.textDecoration,
    )
}

@Composable
private fun Children(
    node: Block,
    editor: Controls,
    image: RenderImage,
) {
    node.children.forEach { child -> key(child.id) { RenderBlock(child, editor, image) } }
}

@Composable
private fun Quote(
    node: Block,
    editor: Controls,
    image: RenderImage,
) {
    val palette = LocalHulyColors.current
    val accent = node.kind == "callout"
    val bar = if (accent) palette.priorityLow else palette.borderStrong
    val background = if (accent) bar.copy(alpha = 0.12f) else palette.surface1
    Column(
        Modifier
            .background(background, RoundedCornerShape(10.dp))
            .drawBehind {
                val edge = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width
                drawLine(bar, Offset(edge, 0f), Offset(edge, size.height), 3.dp.toPx())
            }.padding(start = if (accent) 12.dp else 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
    ) {
        if (accent) Text(node.attr("icon").ifBlank { "ⓘ" }, fontSize = 20.sp)
        CompositionLocalProvider(LocalQuote provides !accent) { Children(node, editor, image) }
    }
}

@Composable
private fun Outline(
    node: Block,
    editor: Controls,
    image: RenderImage,
) {
    val start = node.attr("start").toIntOrNull() ?: 1
    Column {
        node.children.forEachIndexed { index, item ->
            key(item.id) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (item.kind) {
                        "taskItem", "todoItem" ->
                            Checkbox(
                                item.attr("checked") == "true",
                                enabled = editor.writable,
                                onCheckedChange = { editor.action(item, "check", "checked", it) },
                            )
                        else -> Text(if (node.kind == "orderedList") "${start + index}. " else "• ")
                    }
                    CompositionLocalProvider(LocalChecked provides (item.attr("checked") == "true")) {
                        Column { Children(item, editor, image) }
                    }
                }
            }
        }
        if (editor.writable) {
            TextButton(onClick = {
                editor.action(node, "addItem")
            }) { Text(stringResource(R.string.editor_add_item)) }
        }
    }
}

@Composable
private fun Grid(
    node: Block,
    editor: Controls,
    image: RenderImage,
) {
    val palette = LocalHulyColors.current
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        node.children.forEach { row ->
            Row {
                row.children.forEach { cell ->
                    val color = if (cell.kind == "tableHeader") palette.surface2 else palette.surface1
                    Column(
                        Modifier
                            .width(184.dp)
                            .background(color)
                            .border(0.5.dp, palette.borderStrong)
                            .hulyFocusRing()
                            .padding(12.dp),
                    ) {
                        Children(cell, editor, image)
                    }
                }
            }
        }
        if (editor.writable) {
            Row {
                TextButton(onClick = { editor.action(node, "addRow") }) { Text(stringResource(R.string.editor_row)) }
                TextButton(
                    onClick = { editor.action(node, "addColumn") },
                ) { Text(stringResource(R.string.editor_column)) }
            }
        }
    }
}

@Composable
private fun UnsupportedNode(node: Block) {
    var reveal by remember { mutableStateOf(false) }
    Surface(color = LocalHulyColors.current.surface2, shape = RoundedCornerShape(10.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(node.kind, style = MaterialTheme.typography.titleMedium)
            Text("This extension is preserved in the document. Open it on desktop to edit.")
            TextButton(onClick = { reveal = !reveal }) { Text(if (reveal) "Hide data" else "Inspect data") }
            if (reveal) SelectionContainer { Text(node.raw) }
        }
    }
}
