// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.monoId
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import kotlinx.collections.immutable.PersistentList

@Stable
internal class DropTargets {
    val bounds = mutableStateMapOf<String, Rect>()
    var highlighted by mutableStateOf<String?>(null)
        private set

    fun point(
        card: ApplicationCard,
        at: Offset,
    ) {
        highlighted = card.choices.firstOrNull { bounds[it.id]?.contains(at) == true }?.id
    }

    fun clear() {
        highlighted = null
    }

    fun drop(
        card: ApplicationCard,
        move: (Record, String) -> Unit,
    ) {
        val destination = highlighted
        clear()
        if (destination != null && destination in bounds && card.choices.any { it.id == destination }) {
            move(card.row, destination)
        }
    }
}

@Composable
internal fun ApplicantBoard(
    columns: PersistentList<FunnelColumn>,
    enabled: Boolean,
    open: (Record) -> Unit,
    move: (Record, String) -> Unit,
) {
    val targets = remember(enabled) { DropTargets() }
    LazyRow(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(columns, key = { it.stage.id }) { lane ->
            val id = lane.stage.id
            DisposableEffect(targets, id) { onDispose { targets.bounds.remove(id) } }
            val color =
                if (targets.highlighted == id) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                }
            Surface(
                Modifier.width(246.dp).fillParentMaxHeight().onGloballyPositioned {
                    targets.bounds[id] =
                        it.boundsInWindow()
                },
                shape = MaterialTheme.shapes.medium,
                color = color,
            ) {
                Column(Modifier.padding(8.dp)) {
                    Text(lane.stage.name + " · " + lane.applications.size, style = MaterialTheme.typography.titleMedium)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(lane.applications, key = { it.row.id }) { card ->
                            ApplicantCell(card, targets, enabled, open, move)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApplicantCell(
    card: ApplicationCard,
    targets: DropTargets,
    enabled: Boolean,
    open: (Record) -> Unit,
    move: (Record, String) -> Unit,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val latest by rememberUpdatedState(move)
    val drag =
        if (!enabled || card.choices.isEmpty()) {
            Modifier
        } else {
            Modifier
                .onGloballyPositioned { origin = it.localToWindow(Offset.Zero) }
                .pointerInput(card, targets) {
                    detectDragGesturesAfterLongPress(
                        onDragEnd = { targets.drop(card, latest) },
                        onDragCancel = targets::clear,
                    ) { change, _ ->
                        change.consume()
                        targets.point(card, origin + change.position)
                    }
                }
        }
    Surface(onClick = { open(card.row) }, modifier = drag.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(10.dp)) {
            Text(card.name, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            Row {
                Text(card.row.attr("identifier"), Modifier.weight(1f).padding(vertical = 10.dp), style = monoId)
                if (card.choices.isNotEmpty()) StageMenu(card, enabled, move)
            }
        }
    }
}

@Composable
private fun StageMenu(
    card: ApplicationCard,
    enabled: Boolean,
    move: (Record, String) -> Unit,
) {
    var expanded by remember(card, enabled) { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }, enabled = enabled) { Text("Move") }
        DropdownMenu(expanded, { expanded = false }) {
            card.choices.forEach { target ->
                DropdownMenuItem(text = { Text(target.name) }, onClick = {
                    expanded = false
                    move(card.row, target.id)
                })
            }
        }
    }
}
