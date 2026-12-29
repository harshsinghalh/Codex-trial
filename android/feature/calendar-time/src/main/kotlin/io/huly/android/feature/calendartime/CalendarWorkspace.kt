// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.cachedMembership
import io.huly.android.core.enginebridge.match
import io.huly.android.core.enginebridge.membership
import io.huly.android.core.enginebridge.records
import io.huly.android.nativebridge.Engine
import kotlinx.collections.immutable.PersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

private const val PAGE = 400
private const val MAX_ROWS = 50000
private const val CONTACT = "contact:class:Person"

internal fun request(
    kind: String,
    after: String?,
    filter: String = "{}",
): Query {
    val where = JSONObject(filter)
    if (after != null) where.put("_id", JSONObject().put("\$gt", after))
    return Query(kind, where.toString(), """{"sort":{"_id":1},"limit":$PAGE}""")
}

internal fun Collaboration.pages(
    kind: String,
    after: String? = null,
    offset: Int = 0,
    filter: String = "{}",
): Flow<PersistentList<Record>> =
    channelFlow {
        watch(request(kind, after, filter)).collectLatest { block ->
            require(block.size + offset <= MAX_ROWS)
            if (block.size < PAGE) {
                send(block)
            } else {
                val cursor = block.last().id
                require(cursor > after.orEmpty())
                pages(kind, cursor, offset + block.size, filter).collect { send(block.addAll(it)) }
            }
        }
    }

private fun List<Record>.objects() = map { Json.parseToJsonElement(it.json).jsonObject }

private fun Membership.calendarIdentity(space: String) = Identity(space, account, primary, identities, !readOnly)

private class OpenCalendar(
    val snapshot: CalendarSnapshot,
    val person: String?,
)

private fun Collaboration.calendar(space: String): Flow<OpenCalendar?> =
    combine(
        membership(),
        pages(CALENDAR),
        pages(EVENT),
        watch(match(CONTACT, "personUuid", account)),
    ) { user, cals, events, people ->
        user?.let {
            val snapshot = CalendarSnapshot(it.calendarIdentity(space), cals.objects(), events.objects())
            OpenCalendar(snapshot, people.firstOrNull()?.id)
        }
    }.flowOn(Dispatchers.Default)

@Composable
fun WorkspaceCalendar(
    client: Collaboration,
    space: String,
) {
    key(client, space) { CalendarContent(client, space) }
}

@Composable
private fun CalendarContent(
    client: Collaboration,
    space: String,
) {
    val work = rememberOperations()
    val changes = remember(client, space) { client.calendar(space).catch { work.failed("Calendar sync unavailable") } }
    val state by changes.collectAsStateWithLifecycle(null)
    Column {
        work.Feedback()
        val current = state
        if (current == null) {
            Text("Waiting for your workspace calendar and permissions")
        } else {
            CalendarScreen(current.snapshot, current.person, plan = { day ->
                if (current.person != null && current.snapshot.choices.isNotEmpty()) {
                    PlannerButton(client, current.snapshot, space, current.person, day)
                }
            }) { edit ->
                work.run("Unable to save this event. Check permissions and reconnect.") {
                    val change = edit.scoped(space, client.account, client.actor())
                    client.data.write(change)
                }
            }
        }
    }
}

private fun Engine.localPages(kind: String): List<Record> =
    buildList {
        while (true) {
            val after = lastOrNull()?.id
            val page = request(kind, after)
            val rows = records(query(page.type, page.filter, page.options))
            require(size + rows.size <= MAX_ROWS)
            addAll(rows)
            if (rows.size < PAGE) break
            require(rows.last().id > after.orEmpty())
        }
    }

fun Engine.cachedAgenda(
    workspace: String,
    account: String,
    day: LocalDate,
    zone: ZoneId,
): Agenda? {
    val identity = cachedMembership(account)?.calendarIdentity(workspace) ?: return null
    val data = CalendarSnapshot(identity, localPages(CALENDAR).objects(), localPages(EVENT).objects(), zone)
    return data.agenda(day)
}
