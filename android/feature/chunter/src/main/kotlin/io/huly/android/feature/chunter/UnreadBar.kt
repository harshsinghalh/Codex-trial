// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.membership
import kotlinx.collections.immutable.PersistentList
import kotlinx.coroutines.flow.catch

@Composable
internal fun UnreadBar(
    room: String,
    messages: PersistentList<Record>,
    client: Collaboration,
    work: Operations,
    more: Boolean,
    earlier: () -> Unit,
    jump: (Int) -> Unit,
) {
    val account = remember(client) { client.membership().catch { work.failed("Read status unavailable") } }
    val user by account.collectAsStateWithLifecycle(null)
    val contexts =
        work.rows("cursor.$room", "Cannot load read position") {
            client.watch(contexts(room, client.account))
        }
    val context = contexts.singleOrNull()
    val member = user
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        if (more) TextButton(onClick = earlier) { Text("Load earlier") }
        if (context != null && member != null) {
            val alerts =
                work.rows("alert." + context.id, "Cannot load unread alerts") {
                    client.watch(context.unread(true))
                }
            val cursor =
                remember(room, context, member, alerts) { ReadCursor(room, context, member, alerts.firstOrNull()) }
            val first = remember(messages, cursor) { cursor.firstUnread(messages) }
            if (first >= 0) {
                val partial = more && (messages.last().time("createdOn") ?: 0) > (cursor.since ?: 0)
                TextButton(onClick = { jump(first) }) {
                    Text(if (partial) "Oldest loaded unread" else "Jump to unread")
                }
            }
            if (!member.readOnly && (first >= 0 || alerts.isNotEmpty())) {
                TextButton(enabled = !work.busy, onClick = {
                    work.run("Could not mark conversation read") {
                        val all = client.data.query(context.unread(false))
                        val batches = cursor.markRead(all, System.currentTimeMillis())
                        for (batch in batches) client.commit(batch)
                    }
                }) { Text("Mark read") }
            }
        }
    }
}
