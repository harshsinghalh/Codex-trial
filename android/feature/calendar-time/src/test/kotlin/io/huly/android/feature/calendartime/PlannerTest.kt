// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.groupEnvelope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

internal fun planner(
    vararg records: Record,
    canWrite: Boolean = true,
): WorkQueue {
    val actor = Identity("space", "account", "social", emptySet(), canWrite)
    val cal =
        buildJsonObject {
            put("_id", "owner")
            put("_class", CALENDAR)
            put("user", "social")
            put("access", "owner")
        }
    val snapshot = CalendarSnapshot(actor, listOf(cal), emptyList(), ZoneOffset.UTC)
    return WorkQueue(snapshot, "employee", records.toList())
}

internal fun assignment(
    kind: String = TRACKER_ISSUE,
    owner: String = "employee",
    done: Boolean = false,
): Record {
    val id = if (kind == TRACKER_ISSUE) "issue" else "todo"
    val data =
        buildJsonObject {
            put("_id", id)
            put("_class", kind)
            put("title", "Design review")
            put("space", "project")
            if (kind == TRACKER_ISSUE) {
                put("assignee", owner)
            } else {
                put("user", owner)
                put("rank", "0|hzzzzz:")
                put("description", "Design brief")
                put("visibility", "public")
                put("attachedTo", "issue")
                put("attachedToClass", TRACKER_ISSUE)
                if (done) put("doneOn", 500L)
            }
        }
    return Record(id, kind, "Design review", data.toString())
}

class PlannerTest {
    @Test fun issueCreatesPrivateTaskAndLinkedBlockTogether() {
        val queue = planner(assignment())
        val booking = Booking("owner", queue.rows.single(), 50_000)
        val changes =
            queue.changes(booking, "space", "account", "social") { left, right ->
                assertNull(left)
                assertNull(right)
                "0|hzzzzz:"
            }
        val group = Json.parseToJsonElement(groupEnvelope(changes, "social")).jsonObject
        assertEquals("core:class:TxApplyIf", group.text("_class"))
        val txs = group.array("txes")
        assertEquals(2, txs.size)
        val task = txs.first().jsonObject
        val slot = txs.last().jsonObject
        assertEquals(TASK, task.text("objectClass"))
        assertEquals("time:space:ToDos", task.text("objectSpace"))
        assertEquals("issue", task.text("attachedTo"))
        assertEquals(TRACKER_ISSUE, task.text("attachedToClass"))
        assertEquals("todos", task.text("collection"))
        val attrs = task.getValue("attributes").jsonObject
        assertEquals("employee", attrs.text("user"))
        assertEquals("private", attrs.text("visibility"))
        assertEquals("project", attrs.text("attachedSpace"))
        assertEquals(WORK_SLOT, slot.text("objectClass"))
        assertEquals("workslots", slot.text("collection"))
        assertEquals(task.text("objectId"), slot.text("attachedTo"))
        val body = slot.getValue("attributes").jsonObject
        assertEquals("freeBusy", body.text("visibility"))
        assertEquals("social", body.text("user"))
        assertEquals(listOf(JsonPrimitive("employee")), body.array("participants"))
        assertEquals(HALF_HOUR, body.time("dueDate") - body.time("date"))
    }

    @Test fun linkedTaskPreventsDuplicateAndPreservesProjectClass() {
        for (kind in listOf(TASK, PROJECT_TASK)) {
            val queue = planner(assignment(), assignment(kind))
            val selected = queue.rows.single()
            val change =
                queue
                    .changes(Booking("owner", selected, 0), "space", "account", "social")
                    .single()
            assertEquals(kind, change.link?.type)
            assertEquals("todo", change.link?.id)
            val values = Json.parseToJsonElement(change.body).jsonObject
            assertEquals("public", values.text("visibility"))
            assertEquals("Design brief", values.text("description"))
        }
    }

    @Test fun filtersClosedAndForeignAssignments() {
        val queue = planner(assignment(owner = "other"), assignment(TASK, done = true), assignment(TASK, "other"))
        assertTrue(queue.rows.isEmpty())
        val match = request(TASK, "last", """{"user":"employee"}""")
        assertEquals("employee", Json.parseToJsonElement(match.filter).jsonObject.text("user"))
    }

    @Test fun noEnqueueForForeignCalendarAccountOrGuest() {
        val row = assignment(TASK)
        val queue = planner(row)
        val booking = Booking("owner", queue.rows.single(), 0)
        val other = Booking("other", queue.rows.single(), 0)
        assertThrows(IllegalArgumentException::class.java) { queue.changes(other, "space", "account", "social") }
        assertThrows(IllegalArgumentException::class.java) { queue.changes(booking, "other", "account", "social") }
        assertThrows(IllegalArgumentException::class.java) { queue.changes(booking, "space", "other", "social") }
        assertThrows(IllegalArgumentException::class.java) { queue.changes(booking, "space", "account", "other") }
        assertThrows(IllegalArgumentException::class.java) {
            planner(row, canWrite = false).changes(booking, "space", "account", "social")
        }
    }

    @Test fun workSlotSurvivesCalendarReadAndReschedule() {
        val queue = planner(assignment(TASK))
        val booking = Booking("owner", queue.rows.single(), 0)
        val slot = queue.changes(booking, "space", "account", "social").single()
        val link = requireNotNull(slot.link)
        val row =
            buildJsonObject {
                Json.parseToJsonElement(slot.body).jsonObject.forEach { (k, v) -> put(k, v) }
                put("_id", slot.id)
                put("_class", slot.type)
                put("createdBy", "social")
                put("space", slot.space)
                put("attachedTo", link.id)
                put("attachedToClass", link.type)
                put("collection", link.name)
            }
        val cal =
            JsonObject(
                mapOf(
                    "_id" to JsonPrimitive("owner"),
                    "_class" to JsonPrimitive(CALENDAR),
                    "user" to JsonPrimitive("social"),
                    "access" to JsonPrimitive("owner"),
                ),
            )
        val data = CalendarSnapshot(queue.calendar.actor, listOf(cal), listOf(row), ZoneOffset.UTC)
        val meeting = data.agenda(LocalDate.ofEpochDay(0)).entries.single()
        assertTrue(meeting.editable)
        assertFalse(meeting.recurring)
        val update = data.revise(meeting, EventDraft(meeting.title, HALF_HOUR, HALF_HOUR * 2)).change
        assertFalse(update.create)
        assertEquals(slot.id, update.id)
        assertEquals(WORK_SLOT, update.type)
        assertEquals(link, update.link)
    }

    @Test fun repeatedHoursHaveDistinctDropTargets() {
        val zone = ZoneId.of("America/New_York")
        assertEquals(46, periods(LocalDate.of(2026, 3, 8), zone).size)
        val times = periods(LocalDate.of(2026, 11, 1), zone)
        assertEquals(50, times.size)
        assertEquals(50, times.distinctBy { it.label }.size)
        val item = planner(assignment()).rows.single()
        val drag = PlanSelection()
        drag.targets[times[2]] = Rect(0f, 0f, 80f, 50f)
        drag.targets[times[4]] = Rect(0f, 50f, 80f, 100f)
        drag.point(Offset(90f, 70f))
        drag.drop(item)
        assertNull(drag.time)
        drag.point(Offset(15f, 70f))
        drag.drop(item)
        assertEquals(times[4], drag.time)
        assertEquals(item, drag.item)
        assertNull(drag.hover)
    }
}
