// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.match
import io.huly.android.core.enginebridge.membership
import io.huly.android.feature.chunter.directRoom
import kotlinx.collections.immutable.PersistentList

private const val PAGE = 100

@Composable
fun ContactDetails(
    item: Record,
    client: Collaboration,
    writable: Boolean,
    open: (Query) -> Unit,
) {
    if (item.type != ORGANIZATION && item.type != PERSON) return
    key(item.id, client) {
        val context = LocalContext.current
        val work = rememberOperations()
        val channels =
            work.rows("channels", "Could not load contact information") {
                client.watch(match(CHANNEL, "attachedTo", item.id))
            }
        val actions = remember(channels) { channels.contactActions(item.id) }
        val employee = remember(item) { item.employee(client.account) }
        work.Feedback()
        ContactButtons(employee, actions, writable && !work.busy, launch = {
            work.run("No compatible app could open this contact method.") { context.startActivity(it.intent()) }
        }) { peer ->
            work.run("Could not start a direct message") {
                val room = client.directRoom(peer)
                open(match(DIRECT, "_id", room))
            }
        }
        Affiliation(item, work, client, open)
        HorizontalDivider()
    }
}

@Composable
internal fun ContactButtons(
    employee: Employee?,
    actions: PersistentList<ContactAction>,
    writable: Boolean,
    launch: (ContactAction) -> Unit,
    message: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        employee?.let { person ->
            Text(if (person.active) "Employee" else "Inactive employee", style = MaterialTheme.typography.labelLarge)
            if (person.position.isNotBlank()) Text(person.position)
            person.peer?.let { peer ->
                TextButton(onClick = { message(peer) }, enabled = writable) { Text("Direct message") }
            }
        }
        actions.forEach { method ->
            TextButton(onClick = { launch(method) }) { Text((if (method.dial) "Call " else "Email ") + method.value) }
        }
    }
}

@Composable
private fun Affiliation(
    item: Record,
    work: Operations,
    client: Collaboration,
    open: (Query) -> Unit,
) {
    var limit by remember { mutableIntStateOf(PAGE) }
    val rows =
        work.rows("membership.$limit", "Could not load memberships") {
            client.watch(item.membershipRequest(limit))
        }
    val request = remember(rows, item) { item.linkedContacts(rows) }
    if (request != null) {
        val links = work.rows(request.filter, "Could not load related contacts") { client.watch(request) }
        Text(
            if (item.type ==
                ORGANIZATION
            ) {
                "Members"
            } else {
                "Organizations"
            },
            style = MaterialTheme.typography.titleMedium,
        )
        LazyColumn(Modifier.heightIn(max = 240.dp)) {
            items(links, key = { it.id }) { record ->
                TextButton(onClick = { open(match(request.type, "_id", record.id)) }) {
                    Text(record.displayName())
                }
            }
        }
    }
    if (rows.size == limit) TextButton(onClick = { limit += PAGE }) { Text("Load more memberships") }
}
