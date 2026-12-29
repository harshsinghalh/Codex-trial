// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class PeriodChoice(
    val start: Long,
    val label: String,
)

internal fun periods(
    day: LocalDate,
    zone: ZoneId,
): PersistentList<PeriodChoice> {
    val until = day.plusDays(1).start(zone)
    val format = DateTimeFormatter.ofPattern("HH:mm")
    return generateSequence(day.start(zone)) { it + HALF_HOUR }
        .takeWhile { it < until }
        .map {
            val time = it.local(zone)
            val overlap = zone.rules.getValidOffsets(time.toLocalDateTime()).size > 1
            val extra = if (overlap) " " + time.offset.id else ""
            PeriodChoice(it, time.format(format) + extra)
        }.toList()
        .toPersistentList()
}

@Stable
internal class PlanSelection {
    var item by mutableStateOf<WorkItem?>(null)
    var time by mutableStateOf<PeriodChoice?>(null)
    var hover by mutableStateOf<PeriodChoice?>(null)
    val targets = mutableStateMapOf<PeriodChoice, Rect>()

    fun point(position: Offset) {
        hover = targets.entries.firstOrNull { position in it.value }?.key
    }

    fun drop(source: WorkItem) {
        hover?.let {
            item = source
            time = it
        }
        hover = null
    }
}

@Composable
internal fun Tasks(
    queue: WorkQueue,
    selection: PlanSelection,
    modifier: Modifier,
) {
    LazyColumn(modifier) {
        items(queue.rows, key = { it.id }) { row ->
            val kind =
                when {
                    row.isIssue -> "Issue"
                    row.parent != null -> "Issue ToDo"
                    else -> "ToDo"
                }
            var origin by remember { mutableStateOf(Offset.Zero) }
            val drag =
                Modifier
                    .onGloballyPositioned { origin = it.localToWindow(Offset.Zero) }
                    .pointerInput(selection, row) {
                        detectDragGesturesAfterLongPress(
                            onDragEnd = { selection.drop(row) },
                            onDragCancel = { selection.hover = null },
                        ) { change, _ ->
                            change.consume()
                            selection.point(origin + change.position)
                        }
                    }
            PlanCell(kind + "\n" + row.title, selection.item == row, drag) { selection.item = row }
        }
    }
}

@Composable
internal fun Times(
    times: PersistentList<PeriodChoice>,
    selection: PlanSelection,
    modifier: Modifier,
) {
    val start = times.indexOfFirst { it.label == "09:00" }.coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = start)
    LazyColumn(modifier, state = state) {
        items(times, key = { it.start }) { time ->
            DisposableEffect(selection, time) {
                onDispose { selection.targets.remove(time) }
            }
            val target = Modifier.onGloballyPositioned { selection.targets[time] = it.boundsInWindow() }
            PlanCell(time.label, (selection.hover ?: selection.time) == time, target) { selection.time = time }
        }
    }
}

@Composable
private fun PlanCell(
    label: String,
    selected: Boolean,
    modifier: Modifier,
    click: () -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = click,
        modifier = modifier.fillMaxWidth().padding(3.dp).heightIn(min = 50.dp),
        shape = MaterialTheme.shapes.small,
        color = if (selected) palette.primaryContainer else palette.surfaceContainer,
    ) {
        Text(label, Modifier.padding(10.dp), maxLines = 4)
    }
}
