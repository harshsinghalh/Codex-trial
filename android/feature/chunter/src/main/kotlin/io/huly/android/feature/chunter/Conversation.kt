// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import io.huly.android.core.enginebridge.match
import io.huly.android.core.enginebridge.patch
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun Conversation(
    room: Record,
    client: Collaboration,
    back: () -> Unit,
) {
    var stack by remember(room.id) { mutableStateOf(persistentListOf<Record>()) }
    val parent = stack.lastOrNull() ?: room
    val pop: () -> Unit = { if (stack.isEmpty()) back() else stack = stack.removeAt(stack.lastIndex) }
    BackHandler(stack.isNotEmpty(), pop)
    key(parent.id) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
            Row {
                TextButton(onClick = pop) { Text("Back") }
                val heading = if (stack.isEmpty()) room.title else "Thread · " + messageText(parent.attr("message"))
                Text(
                    heading,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    modifier = Modifier.padding(12.dp),
                )
            }
            val work = rememberOperations()
            var size by remember { mutableStateOf(CHAT_PAGE) }
            val messages =
                work.rows(parent.id + "." + size, "Could not load conversation") {
                    client.watch(parent.conversation(size))
                }
            work.Feedback()
            Feed(parent.id, messages, client, work, Modifier.weight(1f), messages.size == size, { size += CHAT_PAGE }) {
                stack = stack.add(it)
            }
            Composer(parent, client)
        }
    }
}

private fun related(
    type: String,
    rows: PersistentList<Record>,
): Query {
    val filter = JSONObject().put("attachedTo", JSONObject().put("\$in", JSONArray(rows.map { it.id })))
    return Query(type, filter.toString(), """{"limit":1000}""")
}

@Composable
private fun Feed(
    room: String,
    messages: PersistentList<Record>,
    client: Collaboration,
    work: Operations,
    modifier: Modifier,
    more: Boolean,
    earlier: () -> Unit,
    reply: (Record) -> Unit,
) {
    val ids = remember(messages) { messages.joinToString { it.id } }
    val saved = work.rows("saved", "Cannot load saved messages") { client.watch(match(SAVED, "space", PERSONAL)) }
    val activity = work.rows("react.$ids", "Cannot load reactions") { client.watch(related(REACTION, messages)) }
    val files = work.rows("audio.$ids", "Cannot load attachments") { client.watch(related(ATTACHMENT, messages)) }
    val pins = remember(messages) { messages.filter { JSONObject(it.json).optBoolean("isPinned") } }
    var mode by remember { mutableStateOf("All") }
    val marks = remember(saved) { saved.associateBy { it.attr("attachedTo") } }
    val shown =
        when (mode) {
            "Pinned" -> pins
            "Saved" -> messages.filter { it.id in marks }
            else -> messages
        }
    val reactions = remember(activity) { activity.groupBy { it.attr("attachedTo") } }
    val attachments = remember(files) { files.groupBy { it.attr("attachedTo") } }
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Column(modifier) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("All", "Pinned", "Saved").forEach { FilterChip(it == mode, { mode = it }, { Text(it) }) }
            if (scroll.firstVisibleItemIndex > 0) {
                TextButton(onClick = {
                    scope.launch { scroll.animateScrollToItem(0) }
                }) { Text("Latest") }
            }
        }
        if (mode == "All") {
            UnreadBar(room, messages, client, work, more, earlier) { index ->
                scope.launch { scroll.scrollToItem(index) }
            }
        }
        if (shown.isEmpty()) Text("No messages here.")
        LazyColumn(state = scroll, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.id }) { entry ->
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        val author = entry.attr("createdBy").ifEmpty { entry.attr("modifiedBy") }
                        Text(author, style = MaterialTheme.typography.labelMedium)
                        Text(messageText(entry.attr("message")))
                        attachments[entry.id].orEmpty().forEach { file ->
                            if (file
                                    .attr(
                                        "type",
                                    ).startsWith("audio/")
                            ) {
                                VoicePlayer(file.attr("file"), client)
                            } else {
                                Text(file.title)
                            }
                        }
                        val reacts = reactions[entry.id].orEmpty().toPersistentList()
                        MessageActions(entry, marks[entry.id], reacts, work, client) { reply(entry) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageActions(
    message: Record,
    saved: Record?,
    reactions: PersistentList<Record>,
    work: Operations,
    client: Collaboration,
    reply: () -> Unit,
) {
    val pinned = JSONObject(message.json).optBoolean("isPinned")
    val counts = remember(reactions) { reactions.groupingBy { it.attr("emoji") }.eachCount() }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(onClick = reply) { Text("Reply") }
        TextButton(enabled = !work.busy, onClick = {
            work.run("Cannot change pin") { client.data.write(message.patch(JSONObject().put("isPinned", !pinned))) }
        }) { Text(if (pinned) "Unpin" else "Pin") }
        TextButton(enabled = !work.busy, onClick = {
            work.run("Cannot change saved message") { client.data.write(saved?.remove() ?: message.saveLater()) }
        }) { Text(if (saved != null) "Unsave" else "Save") }
        (listOf("👍", "❤️", "🎉") + counts.keys).distinct().forEach { emoji ->
            TextButton(enabled = !work.busy, onClick = {
                work.run("Cannot change reaction") {
                    val me = client.actor()
                    val own = reactions.firstOrNull { it.attr("emoji") == emoji && it.attr("createBy") == me }
                    client.data.write(own?.remove() ?: message.react(emoji, me))
                }
            }) { Text(emoji + " " + counts[emoji]?.toString().orEmpty()) }
        }
    }
}
