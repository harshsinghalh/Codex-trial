// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.match
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
internal fun PlannerButton(
    client: Collaboration,
    snapshot: CalendarSnapshot,
    space: String,
    person: String,
    day: Long,
) {
    var open by remember(client, space, person) { mutableStateOf(false) }
    TextButton({ open = true }) { Text("Plan") }
    if (!open) return
    val work = rememberOperations()
    val stream =
        remember(snapshot, person) {
            combine(
                client.pages(TASK, filter = match(TASK, "user", person).filter),
                client.pages(TRACKER_ISSUE, filter = match(TRACKER_ISSUE, "assignee", person).filter),
            ) { tasks, issues -> WorkQueue(snapshot, person, tasks + issues) }
                .flowOn(Dispatchers.Default)
                .catch { work.failed("Could not load your tasks. Reopen Planner to retry.") }
        }
    val queue by stream.collectAsStateWithLifecycle(null)
    val current = queue?.takeIf { it.calendar === snapshot && it.person == person }
    val close = { if (!work.busy) open = false }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Planner", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(close, enabled = !work.busy) { Text("Close") }
                }
                work.Feedback()
                if (current == null) {
                    if (work.error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    Schedule(current, day, work.busy) { request ->
                        work.run("Scheduling failed. Check the workspace and retry.") {
                            val changes =
                                withContext(Dispatchers.Default) {
                                    current.changes(request, space, client.account, client.actor())
                                }
                            client.commit(changes)
                            open = false
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Schedule(
    queue: WorkQueue,
    day: Long,
    busy: Boolean,
    submit: (Booking) -> Unit,
) {
    val choices = queue.calendar.choices
    var source by remember(choices) { mutableStateOf(choices.first().id) }
    var date by remember(day) { mutableLongStateOf(day) }
    val selection = remember(queue, date) { PlanSelection() }
    val times = remember(queue, date) { periods(LocalDate.ofEpochDay(date), queue.calendar.zone) }
    Column(Modifier.fillMaxSize()) {
        DateButton(date) { date = it }
        Options(choices.map { it.id }.toPersistentList(), source, { id ->
            choices.first { it.id == id }.label
        }) { source = it }
        if (queue.rows.isEmpty()) {
            Text("No open ToDos or assigned issues.")
        } else {
            Text("Drag a task to a time, or tap both. Each slot lasts 30 minutes.")
            Row(Modifier.weight(1f)) {
                Tasks(queue, selection, Modifier.weight(1f))
                Times(times, selection, Modifier.weight(1f))
            }
            val target = selection.item
            val slot = selection.time
            Text(target?.title ?: "Select a task", maxLines = 2, style = MaterialTheme.typography.titleSmall)
            Button(onClick = {
                if (target != null && slot != null) submit(Booking(source, target, slot.start))
            }, enabled = !busy && slot != null && target != null, modifier = Modifier.fillMaxWidth()) {
                Text(slot?.let { "Schedule at " + it.label } ?: "Choose a time")
            }
        }
    }
}
