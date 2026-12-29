// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.match
import io.huly.android.core.enginebridge.officePresence
import io.huly.android.nativebridge.OfficeAction
import kotlinx.collections.immutable.PersistentList

private const val PAGE = 200

@Composable
fun VirtualOffice(
    profile: Profile,
    space: Space,
    client: Collaboration,
    connected: Boolean,
    desk: OfficeDesk,
    open: (Query) -> Unit,
) {
    val work = rememberOperations()
    val context = LocalContext.current
    val microphone = withMicrophone(connected)
    val join: ((SpaceRoom) -> Unit)? =
        microphone?.let { launch ->
            { room -> launch { OfficeCalls.join(context, client, profile, space, room.source) } }
        }
    val knock: ((SpaceRoom) -> Unit)? =
        if (join != null && desk.self != null && desk.waiting == null) {
            { room -> desk.send(OfficeAction.Knock(room.source.id)) }
        } else {
            null
        }
    var limit by remember { mutableIntStateOf(PAGE) }
    var revision by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(false) }
    LifecycleStartEffect(client) {
        visible = true
        onStopOrDispose { visible = false }
    }
    val options = """{"sort":{"_id":1},"limit":$limit}"""
    val floors = work.rows("floors.$limit", "Could not load floors") { client.watch(Query(FLOOR, options = options)) }
    val rooms = work.rows("rooms.$limit", "Could not load rooms") { client.watch(Query(ROOM, options = options)) }
    val bot =
        work
            .rows("assistant", "Could not identify shared participants") {
                client.watch(match(SOCIAL, "key", BOT_KEY))
            }.firstOrNull()
            ?.attr("attachedTo")
    val presence =
        key(connected, visible, revision, client) {
            if (connected && visible) {
                val source = remember { client.officePresence() }
                val people by source.collectAsStateWithLifecycle(null)
                people
            } else {
                null
            }
        }
    val directory = remember(floors, rooms, presence, bot) { office(floors, rooms, presence, bot) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        work.Feedback()
        Row {
            Text("Virtual office", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (connected) TextButton(onClick = { revision++ }) { Text("Refresh") }
        }
        if (presence == null) Text(if (connected) "Presence unavailable" else "Offline · Presence unavailable")
        if (rooms.size == limit || floors.size == limit) {
            TextButton(onClick = { limit += PAGE }) { Text("Load more rooms and floors") }
        }
        RoomDirectory(directory, join, knock, open)
    }
}

@Composable
internal fun RoomDirectory(
    directory: PersistentList<SpaceRoom>,
    join: ((SpaceRoom) -> Unit)? = null,
    knock: ((SpaceRoom) -> Unit)? = null,
    open: (Query) -> Unit,
) {
    val floors = remember(directory) { directory.map { it.floor }.distinct() }
    var selected by remember(floors) { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    val visible =
        remember(directory, search, selected) {
            directory.filter { room ->
                (selected == null || room.floor == selected) &&
                    (
                        room.source.title.contains(search.trim(), true) ||
                            room.people?.any { it.name.contains(search.trim(), true) } == true
                    )
            }
        }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(search, {
            search = it
        }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Room or person") })
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChip(selected == null, { selected = null }, { Text("All floors") }) }
            items(floors, key = { it }) { floor ->
                FilterChip(selected == floor, { selected = floor }, { Text(floor) })
            }
        }
        if (visible.isEmpty()) Text(if (directory.isEmpty()) "No rooms loaded." else "No matching rooms.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(visible, key = { it.source.id }) { room -> OfficeRoom(room, join, knock, open) }
        }
    }
}

@Composable
private fun OfficeRoom(
    room: SpaceRoom,
    join: ((SpaceRoom) -> Unit)?,
    knock: ((SpaceRoom) -> Unit)?,
    open: (Query) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(room.source.title, style = MaterialTheme.typography.titleMedium)
            Text(room.floor + " · " + room.mode + " · " + room.access, style = MaterialTheme.typography.bodySmall)
            room.people?.let { roster ->
                if (roster.isEmpty()) Text("Empty", style = MaterialTheme.typography.labelLarge)
                roster.forEach { person ->
                    TextButton(onClick = { open(match(PERSON, "_id", person.person)) }) { Text(person.name) }
                }
            }
            if (join != null && room.source.videoMode() != null) {
                TextButton(onClick = { join(room) }) { Text("Join " + room.mode.lowercase() + " room") }
            }
            if (knock != null && room.source.videoMode(1) != null) {
                TextButton(onClick = { knock(room) }) { Text("Knock") }
            }
            TextButton(onClick = { open(match(room.source.type, "_id", room.source.id)) }) { Text("Room details") }
        }
    }
}
