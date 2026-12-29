// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.patch
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class Triage(
    val ticket: Ticket,
    val status: String = ticket.status,
    val priority: Int = ticket.priority,
) {
    fun change(
        current: Ticket?,
        allowed: Options,
    ): Change? {
        require(current == ticket && ticket.source.type == ISSUE)
        require(priority in Priority.entries.indices)
        require(status == ticket.status || allowed.items.any { it.id == status })
        val fields = JSONObject()
        if (status != ticket.status) fields.put("status", status)
        if (priority != ticket.priority) fields.put("priority", priority)
        return if (fields.length() == 0) null else ticket.source.patch(fields)
    }
}

internal fun triageOptions(
    kinds: List<Record>,
    columns: List<Lane>,
    kind: String,
): Options {
    val allowed = kinds.firstOrNull { it.id == kind }?.statuses().orEmpty()
    val names = columns.associate { it.id to it.title }
    return Options(allowed.distinct().map { Choice(it, names[it] ?: it) }.toPersistentList())
}

internal fun PersistentList<Lane>.findTicket(id: String) =
    firstNotNullOfOrNull { lane -> lane.cards.firstOrNull { it.source.id == id } }

@Composable
internal fun TriageDialog(
    ticket: Ticket,
    current: Ticket?,
    statuses: Options,
    work: Operations,
    close: () -> Unit,
    commit: (Change) -> Unit,
) {
    var edit by remember(ticket) { mutableStateOf(Triage(ticket)) }
    val valid = ticket == current && (edit.status == ticket.status || statuses.items.any { it.id == edit.status })
    val enabled = valid && !work.busy
    AlertDialog(
        onDismissRequest = { if (!work.busy) close() },
        title = { Text("Triage · " + ticket.identifier) },
        text = {
            Column {
                Text(ticket.source.title, maxLines = 2)
                work.Feedback()
                if (!valid && !work.busy) Text("Issue or permissions changed. Close and try again.")
                PickField("Status", statuses, edit.status, enabled) { edit = edit.copy(status = requireNotNull(it)) }
                PickField("Priority", priorityOptions(), edit.priority.toString(), enabled) {
                    edit = edit.copy(priority = requireNotNull(it).toInt())
                }
            }
        },
        confirmButton = {
            val changed = edit.priority != ticket.priority || edit.status != ticket.status
            TextButton(enabled = enabled && changed && edit.priority in Priority.entries.indices, onClick = {
                edit.change(current, statuses)?.let(commit)
            }) { Text("Save changes") }
        },
        dismissButton = { TextButton(enabled = !work.busy, onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun Modifier.triageGesture(
    card: Ticket,
    enabled: Boolean,
    triage: () -> Unit,
): Modifier {
    val action by rememberUpdatedState(triage)
    var drag by remember(card, enabled) { mutableFloatStateOf(0f) }
    if (!enabled) return this
    return offset { IntOffset(drag.roundToInt(), 0) }.pointerInput(card) {
        val threshold = 64.dp.toPx()
        detectHorizontalDragGestures(
            onDragCancel = { drag = 0f },
            onDragEnd = {
                val trigger = abs(drag) >= threshold
                drag = 0f
                if (trigger) action()
            },
        ) { _, dx -> drag = (drag + dx).coerceIn(-threshold * 2, threshold * 2) }
    }
}

@Composable
internal fun TriageRow(
    card: Ticket,
    active: Boolean,
    enabled: Boolean,
    toggle: () -> Unit,
    open: () -> Unit,
    triage: () -> Unit,
) {
    val events =
        Modifier
            .fillMaxWidth()
            .triageGesture(card, enabled, triage)
            .semantics { selected = active }
            .combinedClickable(onLongClick = toggle, onClick = open)
    val palette = MaterialTheme.colorScheme
    Surface(
        events,
        shape = MaterialTheme.shapes.medium,
        color = if (active) palette.primaryContainer else palette.surfaceContainer,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { TicketText(card) }
            if (enabled) TextButton(onClick = triage) { Text("Triage") }
        }
    }
}
