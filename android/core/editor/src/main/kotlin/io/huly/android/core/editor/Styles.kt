// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import io.huly.android.core.designsystem.HulyColors
import io.huly.android.core.designsystem.codeBlock
import io.huly.android.core.designsystem.legible
import io.huly.android.core.enginebridge.Block

private val keywords =
    Regex("""\b(class|interface|fun|val|var|let|fn|def|return|if|else|import|const|true|false|null)\b""")
private val literals = Regex(""""[^"\n]*"|\b\d+(?:\.\d+)?\b""")

internal fun styledText(
    node: Block,
    palette: HulyColors,
    code: Boolean,
): AnnotatedString =
    buildAnnotatedString {
        append(node.text)
        for (mark in node.marks) {
            val style =
                when (mark.name) {
                    "bold" -> SpanStyle(fontWeight = FontWeight.Bold)
                    "italic" -> SpanStyle(fontStyle = FontStyle.Italic)
                    "underline" -> SpanStyle(textDecoration = TextDecoration.Underline)
                    "strike" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                    "code" -> codeBlock.toSpanStyle().copy(background = palette.surface3)
                    "link" ->
                        SpanStyle(
                            color = palette.accentPrimary.legible(palette.surface1),
                            textDecoration = TextDecoration.Underline,
                        )
                    "highlight" -> SpanStyle(background = palette.accentSubtle)
                    else -> continue
                }
            addStyle(style, mark.start, mark.end)
        }
        if (code) {
            highlight(node.text, keywords, palette.priorityLow.legible(palette.surface2))
            highlight(node.text, literals, palette.statusDone.legible(palette.surface2))
        }
    }

private fun AnnotatedString.Builder.highlight(
    text: String,
    pattern: Regex,
    color: Color,
) {
    val style = SpanStyle(color = color)
    pattern.findAll(text).forEach { addStyle(style, it.range.first, it.range.last + 1) }
}
