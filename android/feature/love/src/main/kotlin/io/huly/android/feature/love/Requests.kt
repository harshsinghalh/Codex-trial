// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.nativebridge.OfficeAction
import org.json.JSONObject

private const val EMPLOYEE = "contact:mixin:Employee"
private const val BATCH = 100

@Composable
internal fun OfficeDesk.RequestDialogs() {
    val offer = ready
    val request = incoming
    val pending = waiting
    when {
        offer != null -> {
            val microphone = withMicrophone(true)
            val cancel = { complete(offer, false) }
            AlertDialog(
                onDismissRequest = cancel,
                title = { Text("Join " + offer.title + "?") },
                text = { Text("The room is ready. Microphone access is required for the call.") },
                confirmButton = {
                    TextButton(enabled = microphone != null, onClick = {
                        microphone?.invoke { complete(offer, true) }
                    }) { Text("Join room") }
                },
                dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } },
            )
        }
        request != null -> IncomingRequest(request) { send(OfficeAction.Answer(request.id, it)) }
        pending != null -> WaitingForReply(pending) { send(OfficeAction.Cancel(pending.id)) }
    }
}

@Composable
internal fun IncomingRequest(
    request: Request,
    answer: (Boolean) -> Unit,
) {
    val decline = { answer(false) }
    val message =
        if (request.invitation) {
            request.name + " invited you to " + request.room + "."
        } else {
            request.name + " wants to join " + request.room + "."
        }
    AlertDialog(
        onDismissRequest = decline,
        title = { Text(if (request.invitation) "Meeting invitation" else "Knock at the door") },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = { answer(true) }) { Text(if (request.invitation) "Accept" else "Admit") }
        },
        dismissButton = { TextButton(onClick = decline) { Text("Decline") } },
    )
}

@Composable
internal fun WaitingForReply(
    request: Request,
    cancel: () -> Unit,
) {
    val message = if (request.invitation) "Inviting " + request.name else "Knocking on " + request.room
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(message) },
        text = { Text("Waiting for a reply…") },
        confirmButton = { TextButton(onClick = cancel) { Text("Cancel request") } },
    )
}

internal fun Record.invitable(self: String): Boolean {
    val active = JSONObject(json).optJSONObject(EMPLOYEE)?.opt("active") == true
    return type == PERSON && active && id != self && attr("personUuid").isNotBlank()
}

@Composable
internal fun OfficeDesk.InviteButton() {
    val me = self ?: return
    var choosing by remember(me) { mutableStateOf(false) }
    TextButton(onClick = { choosing = true }, enabled = waiting == null) { Text("Invite") }
    if (choosing && incoming == null) {
        val work = rememberOperations()
        var limit by remember { mutableIntStateOf(BATCH) }
        var search by remember { mutableStateOf("") }
        val options = """{"sort":{"name":1,"_id":1},"limit":$limit}"""
        val people =
            work.rows("invite.$limit", "Could not load employees") {
                client.watch(Query(PERSON, """{"$EMPLOYEE.active":true}""", options))
            }
        val matches =
            remember(people, me, search) {
                people.filter { it.invitable(me) && it.title.contains(search.trim(), true) }
            }
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("Invite a colleague") },
            text = {
                Column {
                    work.Feedback()
                    OutlinedTextField(
                        search,
                        { search = it },
                        Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Name") },
                    )
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(matches, key = { it.id }) { person ->
                            TextButton(onClick = {
                                choosing = false
                                send(OfficeAction.Invite(person.id))
                            }) { Text(person.title) }
                        }
                        if (matches.isEmpty()) item { Text("No matching employees loaded.") }
                        if (people.size == limit) {
                            item {
                                TextButton(onClick = { limit += BATCH }) { Text("Load more") }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text("Close") } },
        )
    }
}
