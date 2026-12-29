// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CalendarIntegrationTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.of(2026, 3, 31)
    private val start = date.start(zone) + 20_123
    private val me = Identity("workspace", "account", "social", setOf("alias"), true)
    private val source =
        buildJsonObject {
            put("_id", "calendar")
            put("_class", CALENDAR)
            put("user", "alias")
            put("access", "writer")
        }

    private fun snapshot(vararg events: JsonObject) = CalendarSnapshot(me, listOf(source), events.toList(), zone)

    private fun change(guests: List<String> = emptyList()) =
        snapshot().create("calendar", EventDraft(" Sync ", start, start + 60_000, guests = guests), "person")

    @Test fun rejectsChangesAcrossWorkspaceAccountOrActor() {
        val write = change()
        assertThrows(IllegalArgumentException::class.java) { write.scoped("wrong", "account", "social") }
        assertThrows(IllegalArgumentException::class.java) { write.scoped("workspace", "wrong", "social") }
        assertThrows(IllegalArgumentException::class.java) { write.scoped("workspace", "account", "alias") }
        assertEquals(EVENT, write.scoped("workspace", "account", "social").type)
    }

    @Test fun envelopeUsesOriginalCollectionAndParticipantContract() {
        val tx = change(listOf("guest@example.org", " guest@example.org ", "")).tx
        assertEquals("core:class:TxCreateDoc", tx.text("_class"))
        assertEquals("core:space:Tx", tx.text("space"))
        assertEquals("calendar:space:Calendar", tx.text("objectSpace"))
        assertEquals("social", tx.text("createdBy"))
        assertEquals("social", tx.text("modifiedBy"))
        assertEquals("events", tx.text("collection"))
        assertEquals(EVENT, tx.text("attachedToClass"))
        assertEquals("calendar:ids:NoAttached", tx.text("attachedTo"))
        val attrs = tx.getValue("attributes").jsonObject
        assertEquals("Sync", attrs.text("title"))
        assertEquals("private", attrs.text("visibility"))
        assertEquals(listOf(JsonPrimitive("guest@example.org")), attrs.array("externalParticipants"))
        assertEquals(listOf(JsonPrimitive("person")), attrs.array("participants"))
    }

    @Test fun malformedGuestsAreRejectedBeforeEnqueue() {
        for (address in listOf("@host", "name@", "a@b@c", "name @host", "a@host\nbad")) {
            assertThrows(IllegalArgumentException::class.java) { change(listOf(address)) }
        }
    }

    @Test fun callerMutationsCannotRewriteViewedEvents() {
        val guests = mutableListOf<JsonElement>(JsonPrimitive("invitee@example.org"))
        val event =
            change()
                .tx
                .getValue("attributes")
                .jsonObject
                .toMutableMap()
        event["_id"] = JsonPrimitive("event")
        event["_class"] = JsonPrimitive(EVENT)
        event["createdBy"] = JsonPrimitive("social")
        event["externalParticipants"] = JsonArray(guests)
        val calendar = snapshot(JsonObject(event))
        event.clear()
        guests.clear()
        val row = calendar.agenda(date).entries.single()
        assertEquals("Sync", row.title)
        assertEquals(listOf("invitee@example.org"), row.guests)
    }

    @Test fun pagingUsesStrictIdCursorAndServerOrder() {
        val cursor = "id\"quoted"
        val first = request(EVENT, null)
        assertEquals("{}", first.filter)
        val next = request(EVENT, cursor)
        val filter = Json.parseToJsonElement(next.filter).jsonObject
        assertEquals(cursor, filter.getValue("_id").jsonObject.text("\$gt"))
        val options = Json.parseToJsonElement(next.options).jsonObject
        assertEquals(400L, options.number("limit"))
        assertEquals(1L, options.getValue("sort").jsonObject.number("_id"))
    }

    @Test fun shortIntervalsRespectCountAndMilliseconds() {
        for ((frequency, unit) in mapOf("SECONDLY" to 1_000L, "MINUTELY" to 60_000L, "HOURLY" to 3_600_000L)) {
            val rule =
                buildJsonObject {
                    put("freq", frequency)
                    put("interval", 2)
                    put("count", 3)
                    put("endDate", start + 4 * unit)
                }
            val chosen = Recurrence(rule).between(start, start + 1, start + 8 * unit, zone)
            assertEquals(listOf(start + 2 * unit, start + 4 * unit), chosen)
        }
    }

    @Test fun calendarButtonsAdvanceByVisiblePeriod() {
        assertEquals(LocalDate.of(2026, 4, 30), PlanView.Month.move(date, 1))
        assertEquals(LocalDate.of(2026, 2, 23), PlanView.Month.first(date))
        assertEquals(LocalDate.of(2026, 3, 30), PlanView.Week.first(date))
        assertEquals(date.minusDays(3), PlanView.Three.move(date, -1))
        assertEquals(date.plusDays(14), PlanView.Agenda.move(date, 1))
    }
}
