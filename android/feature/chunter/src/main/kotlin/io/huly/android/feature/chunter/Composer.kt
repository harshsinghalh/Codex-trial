// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.TypingSignal
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import java.util.UUID

private const val DRAFT_DELAY = 400L
private const val MAX_HINTS = 6

@Composable
internal fun Composer(
    room: Record,
    client: Collaboration,
) {
    val work = rememberOperations()
    val audio = rememberCapture()
    val draft = "chat." + room.id
    val typing = remember(room.id) { TypingSignal() }
    var text by remember(draft) { mutableStateOf<String?>(null) }
    var refs by remember(draft) { mutableStateOf(persistentListOf<Record>()) }
    LaunchedEffect(draft) {
        flow { emit(client.data.draft(draft)) }.catch { emit(null) }.collect { text = it.orEmpty() }
    }
    LaunchedEffect(draft, text) {
        val value = text
        if (value != null) {
            delay(DRAFT_DELAY)
            flow {
                client.data.save(draft, value.ifBlank { null })
                emit(Unit)
            }.catch { work.failed("Cannot save draft") }.collect {}
        }
    }
    val value = text.orEmpty()
    Column(Modifier.fillMaxWidth()) {
        Presence(client, room, typing)
        work.Feedback()
        audio.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Suggestions(client, value.substringAfterLast(' ').substringAfterLast('\n')) { choice ->
            text = value.substring(0, value.lastIndexOfAny(charArrayOf(' ', '\n')) + 1) + choice.token() + " "
            refs = refs.add(choice)
        }
        MessageField(value, enabled = text != null && !work.busy, edit = {
            text = it
            typing.edit(it.isNotBlank())
        })
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            VoiceControl(audio, !work.busy)
            val ready = value.isNotBlank() || audio.clip != null
            TextButton(enabled = ready && !work.busy && !audio.recording, onClick = {
                work.run("Message could not be queued. Retry when connected.") {
                    client.send(room, composeMessage(value, refs), audio.clip)
                    typing.edit(false)
                    audio.discard()
                    text = ""
                    refs = persistentListOf()
                }
            }) { Text(if (audio.clip == null) "Send" else "Send voice note") }
        }
    }
}

private suspend fun Collaboration.send(
    target: Record,
    markup: String,
    clip: ByteArray?,
) {
    val message = target.message(markup, clip != null)
    if (clip == null) {
        data.write(message)
    } else {
        val key = UUID.randomUUID().toString()
        uploadVoice(key, clip)
        commit(listOf(message, message.audioAttachment(key, clip.size)))
    }
}

@Composable
internal fun MessageField(
    value: String,
    enabled: Boolean,
    edit: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        edit,
        Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text("Message") },
        maxLines = 5,
    )
}

@Composable
private fun Suggestions(
    client: Collaboration,
    token: String,
    add: (Record) -> Unit,
) {
    val kind =
        when (token.firstOrNull()) {
            '@' -> PERSON
            '#' -> CHANNEL
            else -> return
        }
    val work = rememberOperations()
    val records = work.rows(kind, "Autocomplete unavailable") { client.watch(Query(kind)) }
    work.Feedback()
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        records.filter { it.title.contains(token.drop(1), true) }.take(MAX_HINTS).forEach { item ->
            TextButton(onClick = { add(item) }) { Text(item.title) }
        }
    }
}
