// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.work.VERSION
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONObject

@Composable
fun ShareSheet(
    profile: Profile,
    space: Space,
    client: Collaboration,
) {
    val activity = LocalActivity.current ?: return
    val intent = activity.intent
    var consumed by rememberSaveable { mutableStateOf(false) }
    if (consumed || intent?.isShare() != true) return
    val request = remember(intent) { sharedContent(intent) }
    val dismiss: () -> Unit = {
        consumed = true
        activity.intent = android.content.Intent(activity, activity.javaClass)
    }
    if (request == null) {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("Unable to open this share") },
            text = { Text("Choose text or up to 32 readable items from the Android file picker.") },
            confirmButton = { TextButton(onClick = dismiss) { Text("Close") } },
        )
    } else {
        ShareDialog(profile, space, client, request, dismiss)
    }
}

@Composable
private fun ShareDialog(
    profile: Profile,
    space: Space,
    client: Collaboration,
    request: ShareRequest,
    dismiss: () -> Unit,
) {
    val work = rememberOperations()
    val context = LocalContext.current.applicationContext
    var selection by remember(profile.id, space.id) { mutableStateOf<Record?>(null) }
    val selected = selection
    AlertDialog(
        onDismissRequest = { if (!work.busy) dismiss() },
        title = { Text("Share to " + space.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(profile.label + " · " + profile.front, style = MaterialTheme.typography.labelMedium)
                if (request.text.isNotBlank()) Text(request.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (request.streams.isNotEmpty()) Text("Files · " + request.streams.size)
                work.Feedback()
                if (selected == null) {
                    DestinationPicker(client, work) { selection = it }
                } else {
                    Text("Destination", style = MaterialTheme.typography.labelMedium)
                    Text(selected.destinationLabel(), style = MaterialTheme.typography.titleMedium)
                    if (work.busy) Text("Preparing share…")
                    TextButton(enabled = !work.busy, onClick = { selection = null }) { Text("Change destination") }
                    if (request.streams.isNotEmpty() || selected.isDrive()) EnableProgress()
                }
            }
        },
        confirmButton = {
            if (selected != null) {
                Button(enabled = !work.busy, onClick = {
                    work.run("Could not queue the share. Check file access, free space and your account.") {
                        context.queueShare(request, Destination(profile, space, selected), client)
                        android.widget.Toast
                            .makeText(
                                context,
                                "Queued for " + selected.title,
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        dismiss()
                    }
                }) { Text(if (selected.isDrive()) "Save to Drive" else "Send") }
            }
        },
        dismissButton = { TextButton(enabled = !work.busy, onClick = dismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DestinationPicker(
    client: Collaboration,
    work: Operations,
    choose: (Record) -> Unit,
) {
    var kind by rememberSaveable { mutableStateOf(CHANNEL) }
    val options = listOf(CHANNEL to "Channel", ISSUE to "Issue", DRIVE to "Drive")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (type, label) -> FilterChip(kind == type, { kind = type }, { Text(label) }) }
    }
    key(kind) {
        var parent by remember { mutableStateOf(persistentListOf<Record>()) }
        val folder = parent.lastOrNull()
        val query = folder?.children(FOLDER) ?: Query(kind, options = """{"sort":{"modifiedOn":-1},"limit":500}""")
        val rows = work.rows(kind + query.filter, "Could not open destinations") { client.watch(query) }
        if (folder != null) {
            Row {
                TextButton(onClick = { parent = parent.removeAt(parent.lastIndex) }) { Text("Up") }
                TextButton(
                    onClick = { choose(folder) },
                ) { Text("Use " + folder.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        key(folder?.id) {
            DestinationRows(rows) { if (it.isDrive()) parent = parent.add(it) else choose(it) }
        }
    }
}

internal fun Record.destinationLabel(): String =
    when (type) {
        ISSUE -> attr("identifier") + " · " + title
        CHANNEL -> "#" + title
        else -> title
    }

internal fun Record.children(kind: String): Query {
    val parent = if (type == DRIVE) ROOT else id
    val where = JSONObject().put("space", driveId()).put("parent", parent)
    return Query(kind, where.toString(), """{"sort":{"title":1},"limit":500}""")
}

@Composable
internal fun DestinationRows(
    rows: PersistentList<Record>,
    choose: (Record) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    val visible = remember(search, rows) { rows.filter { it.destinationLabel().contains(search, ignoreCase = true) } }
    OutlinedTextField(search, { search = it }, singleLine = true, label = { Text("Find destination") })
    LazyColumn(Modifier.heightIn(max = 250.dp)) {
        items(visible, key = { it.id }) { item ->
            TextButton(onClick = { choose(item) }, modifier = Modifier.fillMaxWidth()) {
                Text(item.destinationLabel(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun EnableProgress() {
    val context = LocalContext.current
    val manager = context.getSystemService(android.app.NotificationManager::class.java)
    var enabled by remember { mutableStateOf(manager?.areNotificationsEnabled() == true) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { enabled = it }
    if (!enabled && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        TextButton(onClick = {
            permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }) { Text("Enable progress notifications") }
    }
}
