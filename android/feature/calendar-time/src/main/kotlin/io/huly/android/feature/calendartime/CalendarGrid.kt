// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val HOUR_MS = 3600000L

@Composable
internal fun Month(
    period: Period,
    page: Agenda,
    select: (Long) -> Unit,
) {
    val counts = remember(page, period) { (0 until period.days).map { period.entries(page, it).size } }
    val today = LocalDate.now(ZoneId.of(period.zoneId))
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Row {
            DayOfWeek.entries.forEach {
                Text(it.name.take(2), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
        }
        repeat(6) { week ->
            Row {
                repeat(7) { index ->
                    val day = week * 7 + index
                    val date = period.date(day)
                    val colors = MaterialTheme.colorScheme
                    val bg = if (date == today) colors.primaryContainer else colors.surfaceContainer
                    Surface(onClick = {
                        select(date.toEpochDay())
                    }, modifier = Modifier.weight(1f).padding(1.dp), color = bg, shape = MaterialTheme.shapes.small) {
                        Column(
                            Modifier.heightIn(min = 52.dp).padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(date.dayOfMonth.toString())
                            if (counts[day] > 0) Text("· " + counts[day], style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Timeline(
    period: Period,
    page: Agenda,
    edit: (Meeting) -> Unit,
) {
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    val state = rememberTransformableState { scale, _, _ -> zoom = (zoom * scale).coerceIn(0.75f, 2.5f) }
    val format = remember { DateTimeFormatter.ofPattern("EEE d MMM") }
    BoxWithConstraints(Modifier.fillMaxSize().transformable(state, canPan = { false })) {
        val width = (maxWidth / period.days).coerceAtLeast(164.dp)
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row {
                repeat(period.days) { index ->
                    Column(Modifier.width(width)) {
                        Text(period.date(index).format(format), Modifier.padding(4.dp))
                        period.entries(page, index).filter { it.allDay }.forEach { event ->
                            Surface(
                                onClick = { edit(event) },
                                enabled = event.editable,
                            ) { Text(event.title, maxLines = 2) }
                        }
                    }
                }
            }
            Row(Modifier.verticalScroll(rememberScrollState())) {
                repeat(period.days) { index ->
                    Box(Modifier.width(width)) { DayColumn(period, index, page, zoom, edit) }
                }
            }
        }
    }
}

@Composable
private fun DayColumn(
    period: Period,
    index: Int,
    page: Agenda,
    zoom: Float,
    edit: (Meeting) -> Unit,
) {
    val slots = remember(period, index, page) { layout(period.entries(page, index)) }
    val start = period.bound(index)
    val end = period.bound(index + 1)
    val hours = (end - start).toFloat() / HOUR_MS
    val clock = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of(period.zoneId))
    val unit = 72.dp * zoom
    BoxWithConstraints(Modifier.fillMaxWidth().height(unit * hours)) {
        val gutter = 42.dp
        repeat(kotlin.math.ceil(hours).toInt()) { hour ->
            val time = Instant.ofEpochMilli(start + hour * HOUR_MS)
            Text(clock.format(time), Modifier.offset(y = unit * hour), style = MaterialTheme.typography.labelSmall)
            HorizontalDivider(Modifier.offset(y = unit * hour).padding(start = gutter))
        }
        slots.forEach { slot ->
            val from = maxOf(slot.item.start, start)
            val to = minOf(slot.item.end, end)
            val width = (maxWidth - gutter) / slot.columns
            val height = (unit * ((to - from).toFloat() / HOUR_MS)).coerceAtLeast(28.dp)
            val top = unit * ((from - start).toFloat() / HOUR_MS)
            val position =
                Modifier
                    .offset(
                        x = gutter + width * slot.column,
                        y = top,
                    ).width(width)
                    .height(height)
                    .padding(1.dp)
            Surface(
                onClick = { edit(slot.item) },
                enabled = slot.item.editable,
                modifier = position,
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(slot.item.title, Modifier.padding(4.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
