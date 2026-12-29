// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import kotlinx.collections.immutable.PersistentList

private const val PER_FRAME = 0.24f

internal fun edge(
    position: Float,
    extent: Int,
    margin: Float,
): Float {
    val zone = minOf(extent / 2f, margin)
    return when {
        position < zone -> -minOf(zone, zone - position) * PER_FRAME
        position > extent - zone -> minOf(zone, position - extent + zone) * PER_FRAME
        else -> 0f
    }
}

@Stable
internal class BoardDrag(
    val across: LazyListState,
    val header: Float,
    val margin: Float,
) {
    val vertical = androidx.compose.runtime.mutableStateMapOf<String, LazyListState>()
    var ticket by mutableStateOf<Ticket?>(null)
        private set
    var target by mutableStateOf<Drop?>(null)
        private set
    var position by mutableStateOf(Offset.Zero)
        private set

    private fun lane(lanes: PersistentList<Lane>): Lane? {
        val item =
            across.layoutInfo.visibleItemsInfo.firstOrNull {
                position.x >= it.offset && position.x < it.offset + it.size
            }
        return item?.let { lanes.getOrNull(it.index) }
    }

    fun begin(
        at: Offset,
        lanes: PersistentList<Lane>,
    ) {
        position = at
        val lane = lane(lanes) ?: return
        val hit =
            vertical[lane.id]?.layoutInfo?.visibleItemsInfo?.firstOrNull {
                position.y - header >= it.offset && position.y - header < it.offset + it.size
            }
        ticket = hit?.let { lane.cards.getOrNull(it.index) }
        target = null
    }

    fun move(
        delta: Offset,
        lanes: PersistentList<Lane>,
    ) {
        position += delta
        val lane = lane(lanes)
        target = lane?.let { destination(it) }
    }

    private fun destination(lane: Lane): Drop? {
        val info = vertical[lane.id]?.layoutInfo ?: return null
        val items = info.visibleItemsInfo
        val first = items.firstOrNull { position.y - header < it.offset + it.size / 2f }
        val index = first?.index ?: items.lastOrNull()?.index?.plus(1) ?: 0
        val before = lane.cards.drop(index).firstOrNull { it.source.id != ticket?.source?.id }
        return Drop(lane.id, before?.source?.id)
    }

    fun canScroll(lanes: PersistentList<Lane>): Boolean {
        if (ticket == null)return false
        val dx = edge(position.x, across.layoutInfo.viewportSize.width, margin)
        val column = lane(lanes)?.let { vertical[it.id] }
        val dy = column?.let { edge(position.y - header, it.layoutInfo.viewportSize.height, margin) } ?: 0f
        return across.canMove(dx) || column?.canMove(dy) == true
    }

    private fun LazyListState.canMove(delta: Float): Boolean =
        when {
            delta < 0f -> canScrollBackward
            delta > 0f -> canScrollForward
            else -> false
        }

    suspend fun autoScroll(lanes: PersistentList<Lane>) {
        val dx = edge(position.x, across.layoutInfo.viewportSize.width, margin)
        if (dx != 0f) across.scrollBy(dx)
        val column = lane(lanes)?.let { vertical[it.id] }
        if (column != null) {
            val dy = edge(position.y - header, column.layoutInfo.viewportSize.height, margin)
            if (dy != 0f) column.scrollBy(dy)
        }
        move(Offset.Zero, lanes)
    }

    fun clear() {
        ticket = null
        target = null
    }
}
