// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import io.huly.android.core.enginebridge.match
import io.huly.android.core.work.VERSION
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONObject

internal const val RESOURCE = "drive:class:Resource"

@Composable
fun DriveBrowser(
    profile: Profile,
    space: Space,
    client: Collaboration,
    open: (Record) -> Unit,
) {
    val work = rememberOperations()
    var stack by remember { mutableStateOf(persistentListOf<Record>()) }
    var grid by rememberSaveable { mutableStateOf(false) }
    var offline by rememberSaveable { mutableStateOf(false) }
    val folder = stack.lastOrNull()
    val request = folder?.children(RESOURCE) ?: Query(DRIVE)
    val up: () -> Unit = { stack = stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = offline || folder != null) { if (offline) offline = false else up() }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            if (!offline && folder != null) TextButton(onClick = up) { Text("Up") }
            Text(
                if (offline) "Offline" else folder?.title ?: "Drives",
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = { offline = !offline }) { Text(if (offline) "Back to Drive" else "Offline") }
            if (!offline) TextButton(onClick = { grid = !grid }) { Text(if (grid) "List" else "Grid") }
        }
        val completed = TransferStatus(profile, space, work)
        work.Feedback()
        if (offline) {
            OfflineFiles(profile, space, client, work)
            return@Column
        }
        if (folder != null) {
            key(folder.id) { FolderActions(Destination(profile, space, folder), client, work) }
        }
        val rows = work.rows(request.filter + completed, "Unable to load Drive") { client.watch(request) }
        key(folder?.id) {
            FileList(rows, grid) { item -> if (item.isDrive()) stack = stack.add(item) else open(item) }
        }
    }
}

@Composable
private fun FolderActions(
    target: Destination,
    client: Collaboration,
    work: Operations,
) {
    var creating by remember { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current.applicationContext
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) {
                work.run("Unable to queue files. Check access and free space.") {
                    val streams = uris.map { it.toString() }.distinct().toPersistentList()
                    context.queueShare(ShareRequest("", streams), target, client)
                }
            }
        }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(enabled = !work.busy, onClick = { creating = true }) { Text("New folder") }
        TextButton(enabled = !work.busy, onClick = { picker.launch(arrayOf("*/*")) }) { Text("Upload") }
        EnableProgress()
    }
    if (creating) {
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("New folder") },
            text = {
                Column {
                    work.Feedback()
                    OutlinedTextField(title, { title = it }, singleLine = true, label = { Text("Folder name") })
                }
            },
            confirmButton = {
                Button(enabled = !work.busy && title.isNotBlank(), onClick = {
                    work.run("Folder creation failed") {
                        client.data.write(target.record.newFolder(title))
                        title = ""
                        creating = false
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { creating = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun FileList(
    rows: PersistentList<Record>,
    grid: Boolean,
    open: (Record) -> Unit,
) {
    val sorted = remember(rows) { rows.sortedWith(compareByDescending<Record> { it.isDrive() }.thenBy { it.title }) }
    if (rows.isEmpty()) Text("No files available here.")
    LazyVerticalGrid(
        columns = if (grid) GridCells.Adaptive(140.dp) else GridCells.Fixed(1),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(sorted, key = { it.id }) { row ->
            Surface(onClick = {
                open(row)
            }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(
                        row.type.substringAfterLast(':'),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        row.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun FileHistory(
    item: Record,
    profile: Profile,
    space: Space,
    client: Collaboration,
    close: () -> Unit,
) {
    val work = rememberOperations()
    val versions =
        work.rows(item.id, "Version history unavailable") {
            client.watch(
                match(VERSION, "attachedTo", item.id).copy(options = """{"sort":{"version":-1},"limit":500}"""),
            )
        }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = close) { Text("Back to Drive") }
        Text(item.title, style = MaterialTheme.typography.headlineSmall)
        Text("Version history", style = MaterialTheme.typography.titleMedium)
        work.Feedback()
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(versions, key = { it.id }) { version ->
                val info = remember(version) { JSONObject(version.json) }
                val current = if (version.id == item.attr("file")) " · Current" else ""
                Text("Version " + info.optInt("version") + current, style = MaterialTheme.typography.titleMedium)
                Text(info.optString("type") + " · " + info.optLong("size") + " bytes")
                Text(
                    java.time.Instant
                        .ofEpochMilli(info.optLong("lastModified"))
                        .toString(),
                )
                PinAction(profile, space, client, version, work)
            }
        }
    }
}
