// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.documents

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.hulyFocusRing
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.WorkspaceData
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray

private const val FAVORITES = "documents.favorites"

@Composable
fun Library(
    rows: PersistentList<Record>,
    data: WorkspaceData,
    focus: FocusRequester,
    open: (String) -> Unit,
) {
    val entries = remember(rows) { rows.map(Record::entry).toPersistentList() }
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var favorites by remember { mutableStateOf(persistentSetOf<String>()) }
    var spaces by remember { mutableStateOf(persistentListOf<Record>()) }
    var team by remember { mutableStateOf<String?>(null) }
    var pinned by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val report: (String?) -> Unit = { error = it }
    LaunchedEffect(data, rows.isEmpty()) {
        safeAction(report) {
            val ids = JSONArray(data.draft(FAVORITES) ?: "[]")
            favorites = (0 until ids.length()).map { ids.getString(it) }.toPersistentSet()
            spaces = data.query(Query(TEAMSPACE))
        }
    }
    val visible =
        remember(entries, team, search, pinned, favorites) {
            entries
                .filter { team == null || team == it.space }
                .filter { !pinned || it.id in favorites }
                .filter { it.record.title.contains(search, true) }
                .sortedBy { leaf ->
                    (ancestry(leaf, entries) + leaf).joinToString("/") { it.rank }
                }.toPersistentList()
        }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Text("Documents", style = MaterialTheme.typography.titleLarge)
        Teams(spaces, team, pinned, { team = it }) { pinned = !pinned }
        OutlinedTextField(
            search,
            { search = it },
            Modifier.fillMaxWidth().focusRequester(focus),
            singleLine = true,
            label = { Text("Filter documents") },
        )
        NewDocument(team, entries, data, report, open)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TreeRows(visible, entries, favorites, open, { item ->
            val next = if (item.id in favorites) favorites.remove(item.id) else favorites.add(item.id)
            scope.launch {
                safeAction(report) {
                    data.save(FAVORITES, JSONArray(next.toList()).toString())
                    favorites =
                        next
                }
            }
        }) { from, to ->
            scope.launch {
                safeAction(report) {
                    require(canMove(from, to, entries))
                    val rank = nextRank(entries, to.id, to.space)
                    data.write(moveDocument(from, to.id, rank))
                }
            }
        }
    }
}

internal suspend fun safeAction(
    report: (String?) -> Unit,
    action: suspend () -> Unit,
) {
    report(null)
    runCatching { action() }.onFailure {
        if (it is CancellationException) throw it
        report("This action could not be completed. Check access, connectivity and the selection.")
    }
}

@Composable
private fun NewDocument(
    team: String?,
    items: PersistentList<Entry>,
    data: WorkspaceData,
    report: (String?) -> Unit,
    open: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember(team) { mutableStateOf("") }
    if (team == null) {
        Text("Select a teamspace to create a document.", Modifier.padding(vertical = 8.dp))
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                name,
                { name = it },
                Modifier.weight(1f),
                label = { Text("New title") },
                singleLine = true,
            )
            Button(onClick = {
                scope.launch {
                    safeAction(report) {
                        val change = createDocument(name.trim(), team, ROOT, nextRank(items, ROOT, team))
                        data.write(change)
                        name = ""
                        open(change.id)
                    }
                }
            }, enabled = name.isNotBlank()) { Text("Create") }
        }
    }
}

@Composable
private fun TreeRows(
    visible: PersistentList<Entry>,
    all: PersistentList<Entry>,
    favorites: PersistentSet<String>,
    open: (String) -> Unit,
    favorite: (Entry) -> Unit,
    move: (Entry, Entry) -> Unit,
) {
    val bounds = remember(visible) { mutableMapOf<String, Rect>() }
    var hovered by remember { mutableStateOf<String?>(null) }
    val palette = LocalHulyColors.current
    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(visible, key = { it.id }, contentType = { DOCUMENT }) { item ->
            val depth = ancestry(item, all).size.coerceAtMost(6)
            Surface(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = (depth * 10).dp)
                        .onGloballyPositioned { bounds[item.id] = it.boundsInWindow() }
                        .pointerInput(visible, item) {
                            var point = androidx.compose.ui.geometry.Offset.Zero
                            detectDragGesturesAfterLongPress(
                                onDragStart = { point = (bounds[item.id]?.topLeft ?: point) + it },
                                onDragCancel = { hovered = null },
                                onDragEnd = {
                                    val target = visible.find { it.id == hovered }
                                    hovered = null
                                    if (target != null && target != item) move(item, target)
                                },
                            ) { change, amount ->
                                change.consume()
                                point += amount
                                hovered = bounds.entries.firstOrNull { it.value.contains(point) }?.key
                            }
                        },
                color = if (item.id == hovered) palette.accentSubtle else palette.surface2,
                shape = MaterialTheme.shapes.medium,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { open(item.id) }, modifier = Modifier.weight(1f).hulyFocusRing()) {
                        Text(item.record.title, Modifier.fillMaxWidth(), fontSize = 14.sp)
                    }
                    TextButton(onClick = { favorite(item) }) { Text(if (item.id in favorites) "Unpin" else "Pin") }
                }
            }
        }
    }
}

@Composable
private fun Teams(
    spaces: PersistentList<Record>,
    team: String?,
    pinned: Boolean,
    choose: (String?) -> Unit,
    toggle: () -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(team == null, { choose(null) }, { Text("All") })
        FilterChip(pinned, { toggle() }, { Text("Favorites") })
        spaces.forEach { space ->
            FilterChip(team == space.id, { choose(space.id) }, { Text(space.title) })
        }
    }
}
