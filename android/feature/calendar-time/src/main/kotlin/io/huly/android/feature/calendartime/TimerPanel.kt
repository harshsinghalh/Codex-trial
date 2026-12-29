// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import android.Manifest
import android.app.NotificationManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.monoId
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.work.FocusSession
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private const val SECOND = 1000L
private const val MINUTE = 60L
private const val HOUR = 3600L

internal fun displayDuration(millis: Long): String {
    val seconds = millis / SECOND
    return String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / HOUR, seconds / MINUTE % MINUTE, seconds % MINUTE)
}

@Composable
internal fun Elapsed(session: FocusSession) {
    val elapsed by produceState(session.elapsed, session) {
        do {
            value = session.duration(SystemClock.elapsedRealtime())
            if (session.running) delay(SECOND - value % SECOND)
        } while (session.running)
    }
    Text(displayDuration(elapsed), style = monoId)
}

@Composable
private fun NotificationChoice() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val context = LocalContext.current
        var enabled by remember {
            mutableStateOf(context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true)
        }
        val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { enabled = it }
        if (!enabled) {
            TextButton(onClick = { request.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text("Allow notifications to pause outside Huly")
            }
        }
    }
}

@Composable
internal fun TimerPicker(
    selected: Record?,
    client: Collaboration,
    work: Operations,
    writable: Boolean,
    start: (String) -> Unit,
) {
    var choice by remember { mutableStateOf(selected?.takeIf { it.type == TRACKER_ISSUE }) }
    var query by remember { mutableStateOf("") }
    val picked = choice
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Focus timer", style = MaterialTheme.typography.titleLarge)
        if (picked == null) {
            val issues = work.rows("timer", "Could not load issues") { client.watch(Query(TRACKER_ISSUE)) }
            val results =
                remember(query, issues) {
                    issues.filter {
                        it.title.contains(query.trim(), true) ||
                            it.attr("identifier").contains(query.trim(), true)
                    }
                }
            OutlinedTextField(
                query,
                { query = it },
                Modifier.fillMaxWidth(),
                label = { Text("Filter loaded issues") },
                singleLine = true,
            )
            LazyColumn(Modifier.heightIn(max = 220.dp)) {
                items(results, key = { it.id }) { row ->
                    TextButton(onClick = { choice = row }, modifier = Modifier.fillMaxWidth()) {
                        Text(row.attr("identifier") + "  " + row.title, maxLines = 2)
                    }
                }
            }
            Text("For other issues, open the issue and choose Timer.")
        } else {
            Text(picked.attr("identifier") + "  " + picked.title, maxLines = 2)
            TextButton(onClick = { choice = null }) { Text("Change issue") }
            NotificationChoice()
            Button(onClick = { start(picked.id) }, enabled = writable && !work.busy) { Text("Start timer") }
        }
    }
}

@Composable
internal fun TimerPanel(
    session: FocusSession,
    writable: Boolean,
    busy: Boolean,
    pause: () -> Unit,
    resume: (String) -> Unit,
    discard: () -> Unit,
    save: (String) -> Unit,
) {
    val date =
        remember(session.date) {
            val local = Instant.ofEpochMilli(session.date).atZone(ZoneId.systemDefault())
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(local)
        }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(session.target.label, style = MaterialTheme.typography.titleLarge, maxLines = 2)
        Text("Started on $date")
        Elapsed(session)
        if (session.running) {
            Text("Pause to review and log this time.")
            Button(onClick = pause, enabled = !busy) { Text("Pause") }
            NotificationChoice()
        } else {
            Paused(session, writable, busy, resume, discard, save)
        }
    }
}

@Composable
private fun Paused(
    session: FocusSession,
    writable: Boolean,
    busy: Boolean,
    resume: (String) -> Unit,
    discard: () -> Unit,
    save: (String) -> Unit,
) {
    var note by remember(session.report, session.submission) { mutableStateOf(session.note) }
    var confirm by remember(session.report) { mutableStateOf(false) }
    val retry = session.submission != null
    Text(if (session.ready) "Report ${session.hours} h" else "Track at least 3.6 seconds to log time.")
    OutlinedTextField(
        note,
        { note = it },
        Modifier.fillMaxWidth(),
        label = { Text("Description") },
        readOnly = retry || busy,
        maxLines = 3,
    )
    if (confirm) {
        val prompt =
            if (retry) {
                "Remove this timer? A queued report will still sync."
            } else {
                "Discard this time without logging it?"
            }
        Text(prompt)
        Row {
            TextButton(onClick = { confirm = false }) { Text("Keep") }
            Button(onClick = discard, enabled = !busy) { Text("Remove timer") }
        }
    } else {
        if (retry) Text("Save was interrupted. Retry uses the original report and description.")
        Button(onClick = { save(note) }, enabled = writable && session.ready && !busy) {
            Text(if (retry) "Retry save" else "Log time")
        }
        Row {
            if (!retry) TextButton(onClick = { resume(note) }, enabled = writable && !busy) { Text("Resume") }
            TextButton(onClick = { confirm = true }, enabled = !busy) { Text("Discard") }
        }
    }
}
