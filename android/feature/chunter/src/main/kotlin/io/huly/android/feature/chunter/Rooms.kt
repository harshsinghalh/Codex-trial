// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import org.json.JSONObject

@Composable
fun Rooms(
    direct: Boolean,
    records: PersistentList<Record>,
    client: Collaboration,
    choose: (String) -> Unit,
) {
    val work = rememberOperations()
    var search by remember(direct) { mutableStateOf("") }
    var adding by remember(direct) { mutableStateOf(false) }
    var privateRoom by remember { mutableStateOf(true) }
    val people = contacts(direct, client, work)
    val directory = people.associate { it.attr("personUuid") to it.title }
    val peers = people.filter { it.attr("personUuid") !in setOf("", client.account) }
    val list = if (adding && direct) peers.toPersistentList() else records
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            val heading = if (direct) "Direct messages" else "Channels"
            Text(heading, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                adding = !adding
                search = ""
            }) { Text(if (adding) "Cancel" else "New") }
        }
        val label = if (adding && !direct) "Channel name" else "Search"
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true)
        work.Feedback()
        if (adding && !direct) {
            Row {
                Checkbox(privateRoom, { privateRoom = it })
                Text("Private", Modifier.padding(12.dp))
                TextButton(enabled = search.isNotBlank() && !work.busy, onClick = {
                    work.run("Unable to create this channel") {
                        val change = chatSpace(client.account, search.trim(), privateRoom, null)
                        client.data.write(change)
                        adding = false
                        search = ""
                        choose(change.id)
                    }
                }) { Text("Create") }
            }
        } else {
            RoomList(list, search, client.account, directory.toPersistentMap()) { room ->
                if (!adding) {
                    choose(room.id)
                } else {
                    work.run("Could not open a conversation") {
                        val id = client.directRoom(room.attr("personUuid"))
                        adding = false
                        search = ""
                        choose(id)
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomList(
    rooms: PersistentList<Record>,
    search: String,
    account: String,
    directory: PersistentMap<String, String>,
    choose: (Record) -> Unit,
) {
    val items =
        remember(rooms, directory, search) {
            rooms
                .map { room ->
                    val others = (room.members() - account).joinToString { directory[it] ?: it }
                    val label = if (room.type == DIRECT) others else room.title
                    room to label.ifBlank { room.id }
                }.filter { it.second.contains(search, true) }
        }
    if (items.isEmpty()) Text("No matching conversations.")
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(items, key = { it.first.id }) { (room, name) ->
            Surface(onClick = {
                choose(room)
            }, color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    val subtitle = if (JSONObject(room.json).optBoolean("private")) "Private" else room.attr("topic")
                    if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun contacts(
    direct: Boolean,
    client: Collaboration,
    work: Operations,
): PersistentList<Record> =
    if (direct) {
        work.rows("people", "Could not load people") {
            client.watch(Query(PERSON))
        }
    } else {
        persistentListOf()
    }
