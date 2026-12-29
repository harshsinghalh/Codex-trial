// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.inbox

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import org.json.JSONObject
import kotlin.math.roundToInt

private const val SNOOZE_KEY = "inbox.snooze"
private const val HOUR = 3600000L
private const val TICK = 30000L

@Composable
fun Inbox(
    rows: PersistentList<Record>,
    client: Collaboration,
    open: (Query) -> Unit,
) {
    val work = rememberOperations()
    var filter by remember { mutableStateOf(Scope.All) }
    var domain by remember { mutableStateOf("") }
    var until by remember(client) { mutableStateOf("{}") }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val incoming = remember(rows) { rows.filter { it.attr("user") == client.account }.map { it.notice() } }
    LaunchedEffect(client) {
        flow { emit(client.data.draft(SNOOZE_KEY)) }.catch { emit(null) }.collect { until = it ?: "{}" }
        while (true) {
            delay(TICK)
            now = System.currentTimeMillis()
        }
    }
    val visible =
        remember(incoming, filter, domain, until, now) {
            val map = JSONObject(until)
            incoming
                .filter {
                    it.visible(filter, map.optLong(it.row.id) > now) && (domain.isBlank() || it.domain == domain)
                }.toPersistentList()
        }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Text("Inbox", style = MaterialTheme.typography.titleLarge)
        FilterRow(Scope.entries.map { it.name }.toPersistentList(), filter.name) { filter = Scope.valueOf(it) }
        val domains = incoming.map { it.domain }.distinct().filter { it.isNotBlank() }
        if (domains.isNotEmpty()) {
            FilterRow((listOf("All domains") + domains).toPersistentList(), domain.ifEmpty { "All domains" }) {
                domain =
                    if (it == "All domains")"" else it
            }
        }
        work.Feedback()
        if (visible.isEmpty())Text("No notifications in this view.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(visible, key = { it.row.id }) { notice ->
                NoticeCard(notice, filter == Scope.Snoozed, !work.busy, {
                    notice.target?.let(open)
                    if (!notice.viewed) {
                        work.run(
                            "Could not mark as read",
                        ) { client.data.write(notice.change(Decision.Read)) }
                    }
                }) { decision ->
                    work.run("Could not update notification") {
                        until = updateNotice(client, notice, decision, until)
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterRow(
    items: PersistentList<String>,
    selection: String,
    choose: (String) -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { value -> FilterChip(value == selection, { choose(value) }, { Text(value) }) }
    }
}

@Composable
internal fun NoticeCard(
    notice: Notice,
    sleeping: Boolean,
    enabled: Boolean,
    open: () -> Unit,
    act: (Decision) -> Unit,
) {
    val read = if (notice.viewed)Decision.Unread else Decision.Read
    val archive = if (notice.archived)Decision.Restore else Decision.Archive
    val snooze = if (sleeping)Decision.Wake else Decision.Snooze
    var delta by remember { mutableFloatStateOf(0f) }
    val latest by androidx.compose.runtime.rememberUpdatedState(act)
    val swipe =
        Modifier.pointerInput(read, archive, enabled) {
            if (enabled) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val distance = 64.dp.toPx()
                        when {
                            delta > distance -> latest(read)
                            delta < -distance -> latest(archive)
                        }
                        delta = 0f
                    },
                    onDragCancel = { delta = 0f },
                ) { change, dx ->
                    change.consume()
                    delta += dx
                }
            }
        }
    Surface(
        modifier =
            swipe
                .offset {
                    IntOffset(delta.roundToInt(), 0)
                }.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(8.dp)) {
            TextButton(onClick = open, enabled = enabled && notice.target != null) {
                Text(
                    if (notice.viewed)notice.label else "●  " + notice.label,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 3,
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                listOfNotNull(read, archive, snooze.takeUnless { notice.archived }).forEach {
                    TextButton(onClick = { act(it) }, enabled = enabled) { Text(it.title) }
                }
            }
        }
    }
}

private suspend fun updateNotice(
    client: Collaboration,
    notice: Notice,
    decision: Decision,
    state: String,
): String {
    val map = JSONObject(state)
    if (decision in listOf(Decision.Snooze, Decision.Wake)) {
        if (decision ==
            Decision.Snooze
        ) {
            map.put(notice.row.id, System.currentTimeMillis() + HOUR)
        } else {
            map.remove(notice.row.id)
        }
        client.data.save(SNOOZE_KEY, map.toString())
    } else {
        client.data.write(notice.change(decision))
    }
    return map.toString()
}
