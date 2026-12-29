// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import androidx.compose.runtime.Immutable
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.CollectionLink
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.documentId
import io.huly.android.nativebridge.between
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

internal const val WORK_SLOT = "time:class:WorkSlot"
internal const val TASK = "time:class:ToDo"
internal const val PROJECT_TASK = "time:class:ProjectToDo"
internal const val TRACKER_ISSUE = "tracker:class:Issue"
private const val NO_PRIORITY = 3
internal const val HALF_HOUR = 1_800_000L

@Immutable
internal data class WorkItem(
    val id: String,
    val type: String,
    val title: String,
    val description: String,
    val issueSpace: String? = null,
    val parent: String? = null,
    val isPublic: Boolean = false,
    val rank: String? = null,
) {
    val isIssue get() = type == TRACKER_ISSUE
}

private fun JsonObject.assigned(
    person: String,
    kind: String,
): Boolean =
    when (kind) {
        TRACKER_ISSUE -> text("assignee") == person && text("space") != null
        TASK, PROJECT_TASK -> text("user") == person && (get("doneOn") ?: JsonNull) == JsonNull
        else -> false
    }

private fun Record.workItem(person: String): WorkItem? {
    val raw = Json.parseToJsonElement(json).jsonObject
    val name = raw.text("title")
    val valid = id.isNotBlank() && raw.text("_id") == id && raw.text("_class") == type
    if (!valid || name == null || !raw.assigned(person, type)) return null
    return when (type) {
        TRACKER_ISSUE -> {
            WorkItem(id, type, name, "", raw.text("space"))
        }
        TASK, PROJECT_TASK -> {
            WorkItem(
                id,
                type,
                name,
                raw.text("description").orEmpty(),
                parent = raw.text("attachedTo").takeIf { raw.text("attachedToClass") == TRACKER_ISSUE },
                isPublic = raw.text("visibility") == "public",
                rank = raw.text("rank"),
            )
        }
        else -> null
    }
}

/** Only present assigned issues which do not already have an open personal task. */
@Immutable
internal class WorkQueue(
    val calendar: CalendarSnapshot,
    val person: String,
    items: List<Record>,
) {
    init {
        require(person.isNotBlank())
    }

    private val active = items.mapNotNull { it.workItem(person) }.distinctBy { it.id }.toPersistentList()
    private val linked = active.mapNotNull { it.parent }.toPersistentSet()
    val rows =
        active
            .filterNot { it.isIssue && it.id in linked }
            .sortedWith(compareBy({ it.isIssue }, { it.rank }, { it.title }, { it.id }))
            .toPersistentList()

    fun changes(
        booking: Booking,
        workspace: String,
        account: String,
        social: String,
        next: (String?, String?) -> String = ::between,
    ): List<Change> {
        val actor = calendar.actor
        require(actor.writable && actor.account == account && actor.primary == social && actor.workspace == workspace)
        require(calendar.choices.any { it.id == booking.source })
        val item = rows.single { it == booking.item }
        val entries = mutableListOf<Change>()
        val parent =
            if (item.isIssue) {
                val rank = next(null, rows.mapNotNull { it.rank }.minOrNull())
                val task = item.asTask(person, rank)
                entries.add(task)
                CollectionLink(task.id, TASK, "workslots")
            } else {
                CollectionLink(item.id, item.type, "workslots")
            }
        val slot = booking.body(person, actor.primary)
        entries.add(Change(documentId(), WORK_SLOT, "calendar:space:Calendar", slot.toString(), true, parent))
        return entries
    }
}

private fun WorkItem.asTask(
    person: String,
    rank: String,
): Change {
    require(isIssue && rank.isNotBlank())
    val body =
        buildJsonObject {
            put("workslots", 0)
            put("title", title)
            put("description", "")
            put("priority", NO_PRIORITY)
            put("visibility", "private")
            put("user", person)
            put("doneOn", JsonNull)
            put("attachedSpace", requireNotNull(issueSpace))
            put("rank", rank)
        }
    val link = CollectionLink(id, type, "todos")
    return Change(documentId(), TASK, "time:space:ToDos", body.toString(), true, link)
}

@Immutable
internal class Booking(
    val source: String,
    val item: WorkItem,
    val start: Long,
) {
    fun body(
        person: String,
        social: String,
    ): JsonObject =
        buildJsonObject {
            put("calendar", source)
            put("eventId", eventId())
            put("date", start)
            put("dueDate", Math.addExact(start, HALF_HOUR))
            put("title", item.title)
            put("description", item.description)
            putJsonArray("participants") { add(person) }
            put("allDay", false)
            put("blockTime", true)
            put("access", "owner")
            put("visibility", if (item.isPublic) "public" else "freeBusy")
            putJsonArray("reminders") {}
            put("user", social)
        }
}
