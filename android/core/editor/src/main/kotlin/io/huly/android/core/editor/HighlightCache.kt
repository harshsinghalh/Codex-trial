// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.text.AnnotatedString
import io.huly.android.core.designsystem.HulyColors
import io.huly.android.core.enginebridge.Block
import io.huly.android.core.enginebridge.Span
import kotlinx.collections.immutable.PersistentList

private const val BUDGET = 128 * 1024
private const val ENTRY_COST = 256
private const val SPAN_COST = 32

@Immutable
internal data class Highlight(
    val clock: Long,
    val marks: PersistentList<Span>,
    val palette: HulyColors,
    val code: Boolean,
    val result: AnnotatedString,
) {
    // Receiving remote Yjs updates need not advance the local journal head.
    fun matches(
        node: Block,
        colors: HulyColors,
        syntax: Boolean,
    ): Boolean = palette == colors && code == syntax && marks == node.marks && result.text == node.text
}

// Owned by one document composition. Keep only the latest revision per text
// block, limiting both empty lines and heavily tokenized code by their cost.
@Stable
internal class HighlightCache : LruCache<String, Highlight>(BUDGET) {
    private fun cost(value: Highlight): Int =
        ENTRY_COST + value.result.length + SPAN_COST * (value.marks.size + value.result.spanStyles.size)

    override fun sizeOf(
        key: String,
        value: Highlight,
    ): Int = cost(value)

    fun render(
        node: Block,
        clock: Long,
        palette: HulyColors,
        code: Boolean,
    ): AnnotatedString {
        val old = get(node.id)
        val result =
            if (old != null && old.matches(node, palette, code)) {
                old.result
            } else {
                styledText(node, palette, code)
            }
        val next = Highlight(clock, node.marks, palette, code, result)
        if (cost(next) <= BUDGET && (old == null || old.clock <= clock)) put(node.id, next)
        return result
    }
}
