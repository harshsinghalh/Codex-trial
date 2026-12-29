// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.PersistentList
import kotlin.math.roundToInt

private val headingHeight = 48.dp

@Composable
internal fun Kanban(
    lanes: PersistentList<Lane>,
    choose: (String) -> Unit,
    drop: (Ticket, Drop) -> Unit,
) {
    val across = rememberLazyListState()
    val density = LocalDensity.current
    val drag = remember(across, density) { with(density) { BoardDrag(across, headingHeight.toPx(), 42.dp.toPx()) } }
    val feedback = LocalHapticFeedback.current
    val current by rememberUpdatedState(lanes)
    val commit by rememberUpdatedState(drop)
    val scrolling by remember(drag) { androidx.compose.runtime.derivedStateOf { drag.canScroll(current) } }
    LaunchedEffect(scrolling, drag) {
        while (drag.canScroll(current)) {
            withFrameNanos {}
            if (drag.canScroll(current))drag.autoScroll(current)
        }
    }
    LaunchedEffect(drag.target) {
        if (drag.target != null) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    val events =
        Modifier.pointerInput(drag) {
            detectDragGesturesAfterLongPress(
                onDragStart = {
                    drag.begin(it, current)
                    if (drag.ticket != null) feedback.performHapticFeedback(HapticFeedbackType.LongPress)
                },
                onDragEnd = {
                    val ticket = drag.ticket
                    val location = drag.target
                    drag.clear()
                    if (ticket != null && location != null) commit(ticket, location)
                },
                onDragCancel = drag::clear,
            ) { change, delta ->
                if (drag.ticket != null) {
                    change.consume()
                    drag.move(delta, current)
                }
            }
        }
    Box(Modifier.fillMaxSize().then(events)) {
        LazyRow(
            Modifier.fillMaxSize(),
            state = across,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            flingBehavior = rememberSnapFlingBehavior(across),
        ) {
            items(lanes, key = { it.id }) { lane -> ColumnLane(lane, drag, choose) }
        }
        Ghost(drag)
    }
}

@Composable
private fun Ghost(drag: BoardDrag) {
    drag.ticket?.let { ticket ->
        Surface(
            modifier =
                Modifier.clearAndSetSemantics {}.width(220.dp).offset {
                    IntOffset(
                        drag.position.x.roundToInt() - 110.dp.roundToPx(),
                        drag.position.y.roundToInt() - 42.dp.roundToPx(),
                    )
                },
            shadowElevation = 12.dp,
            shape = MaterialTheme.shapes.medium,
        ) {
            TicketText(ticket)
        }
    }
}

@Composable
private fun ColumnLane(
    lane: Lane,
    drag: BoardDrag,
    choose: (String) -> Unit,
) {
    val state = rememberLazyListState()
    DisposableEffect(drag, lane.id, state) {
        drag.vertical[lane.id] = state
        onDispose { drag.vertical.remove(lane.id) }
    }
    val focus = drag.target?.takeIf { it.lane == lane.id }
    val colors = MaterialTheme.colorScheme
    val accent = BorderStroke(2.dp, colors.primary)
    Column(Modifier.width(262.dp).fillMaxHeight()) {
        val label = lane.title + " · " + lane.cards.size
        Text(
            label,
            Modifier.height(headingHeight).padding(12.dp),
            style = MaterialTheme.typography.titleMedium,
            color = if (focus == null) colors.onSurface else colors.primary,
        )
        LazyColumn(Modifier.fillMaxSize(), state = state, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(lane.cards, key = { it.source.id }) { ticket ->
                val id = ticket.source.id
                val border = if (focus?.before == id) accent else null
                Surface(
                    onClick = { choose(id) },
                    modifier = Modifier.fillMaxWidth().alpha(if (drag.ticket == ticket) 0.35f else 1f),
                    border = border,
                    shape = MaterialTheme.shapes.medium,
                    color = colors.surfaceContainer,
                ) {
                    TicketText(ticket)
                }
            }
            if (focus != null && focus.before == null) {
                item {
                    Surface(Modifier.fillMaxWidth().height(4.dp), color = colors.primary) {}
                }
            }
        }
    }
}

@Composable
internal fun TicketText(ticket: Ticket) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        val flag = Priority.entries.getOrNull(ticket.priority)?.takeUnless { it == Priority.None }
        val tag = flag?.let { ticket.identifier + "  ·  " + it.name } ?: ticket.identifier
        Text(tag, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(ticket.source.title, style = MaterialTheme.typography.titleMedium, maxLines = 4)
    }
}
