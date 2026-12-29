// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.huly.android.core.designsystem.HulyMotion
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.legible
import io.huly.android.core.enginebridge.Peer
import io.huly.android.core.enginebridge.cursorColor
import kotlinx.collections.immutable.PersistentList
import kotlinx.coroutines.delay

private const val SHADE = 0.22f

private fun colorFor(peer: Peer): Color = Color(android.graphics.Color.parseColor(cursorColor(peer.client)))

internal fun Modifier.highlights(
    layout: TextLayoutResult?,
    peers: PersistentList<Peer>,
): Modifier =
    drawBehind {
        if (layout != null) {
            val length = layout.layoutInput.text.length
            peers.forEach { peer ->
                val a = peer.selection.anchor.coerceIn(0, length)
                val b = peer.selection.head.coerceIn(0, length)
                if (a != b) {
                    val range = layout.getPathForRange(minOf(a, b), maxOf(a, b))
                    drawPath(range, colorFor(peer).copy(alpha = SHADE))
                }
            }
        }
    }

@Composable
internal fun Caret(
    peer: Peer,
    layout: TextLayoutResult,
) {
    val rect = layout.getCursorRect(peer.selection.head.coerceIn(0, layout.layoutInput.text.length))
    val position =
        animateIntOffsetAsState(IntOffset(rect.left.toInt(), rect.top.toInt()), HulyMotion.snap(), label = "Caret")
    val palette = LocalHulyColors.current
    val color = colorFor(peer).legible(palette.surface1)
    val height = with(LocalDensity.current) { rect.height.toDp() }
    var expanded by remember(peer.clock) { mutableStateOf(true) }
    LaunchedEffect(peer.clock) {
        delay(2500)
        expanded = false
    }
    Box(Modifier.offset { position.value }) {
        Box(Modifier.width(2.dp).height(height).background(color))
        if (expanded) {
            Text(
                peer.name,
                Modifier.offset(y = (-18).dp).background(color, CircleShape).padding(horizontal = 6.dp),
                color = palette.surface1,
                fontSize = 10.sp,
                maxLines = 1,
            )
        } else {
            Box(Modifier.size(6.dp).background(color, CircleShape))
        }
    }
}
