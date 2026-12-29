// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import io.huly.android.core.enginebridge.documentId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

internal val Write.tx get() = Json.parseToJsonElement(change.envelope(actor)).jsonObject

class CalendarTest {
    val zone = ZoneId.of("Asia/Kolkata")
    val day = LocalDate.of(2026, 3, 2)
    val hour = 3600000L
    val at = day.start(zone) + hour * 10
    val me = Identity("space", "user", "p1", setOf("p2"), true)

    fun cal(id: String = "c") =
        Json
            .parseToJsonElement(
                """{"_id":"$id","_class":"$CALENDAR","name":"Work",
                    "user":"p2","access":"owner","visibility":"private"}""",
            ).jsonObject

    fun row(
        kind: String = SERIES,
        id: String = "a",
        start: Long = at,
        cal: String = "c",
        edit: JsonObjectBuilder.() -> Unit = {},
    ) = buildJsonObject {
        put("_id", id)
        put("_class", kind)
        put("calendar", cal)
        put("space", "calendar:space:Calendar")
        put("user", "p2")
        put("createdBy", "p2")
        put("access", "writer")
        put("eventId", "abc")
        put("title", "Planning")
        put("location", "Studio")
        put("timeZone", zone.id)
        put("date", start)
        put("dueDate", start + hour)
        put("collection", "events")
        put("attachedToClass", EVENT)
        put("attachedTo", "parent")
        putJsonArray("reminders") { add(900000) }
        if (kind == SERIES) {
            putJsonArray("rules") {
                addJsonObject {
                    put("freq", "DAILY")
                    put("count", 4)
                }
            }
        }
        if (kind == INSTANCE) {
            put("recurringEventId", "abc")
            put("originalStartTime", at)
        }
        edit()
    }

    fun snapshot(vararg e: JsonObject) = CalendarSnapshot(me, listOf(cal(), cal("b")), e.toList(), zone)

    fun reference() = Json.parseToJsonElement(javaClass.getResource("/reference.json")!!.readText()).jsonObject

    @Test fun upstreamCases() {
        val cases = reference().array("fixtures")
        assertEquals(13, cases.size)
        cases.forEach {
            val case = it.jsonObject

            fun run() =
                Recurrence(case.getValue("rule").jsonObject).between(
                    case.time("start"),
                    case.time("from"),
                    case.time("to") + 1,
                    ZoneOffset.UTC,
                )
            if ("error" in case) {
                assertThrows(IllegalArgumentException::class.java) { run() }
            } else {
                assertEquals(case.text("title"), case.times("expected"), run())
            }
        }
    }

    @Test fun generatedIds() {
        assertEquals(reference().text("encoded"), eventId(reference().required("example")))
        val ids = List(10000) { documentId() }
        assertEquals(10000, ids.distinct().size)
        assertTrue(ids.all { it.matches(Regex("[a-f0-9]{24}")) })
    }

    @Test fun cancelAndMove() {
        val a =
            snapshot(
                row(),
                row(INSTANCE, "override", at + DAY + hour),
                row(INSTANCE, "cancel", at + 2 * DAY) {
                    put("originalStartTime", at + 2 * DAY)
                    put("isCancelled", true)
                },
            )
        assertTrue(a.agenda(day).entries.isEmpty())
        assertEquals(listOf(at + DAY, at + DAY + hour, at + 3 * DAY), a.agenda(day, 5).entries.map { it.start })
    }

    @Test fun isolatedExceptions() {
        val a = snapshot(row(), row(id = "b", cal = "b"), row(INSTANCE, "cancel") { put("isCancelled", true) })
        assertEquals(
            "b",
            a
                .agenda(day)
                .entries
                .single()
                .slot.calendar,
        )
    }

    @Test fun monthCountDoesNotRestart() {
        val e =
            row {
                putJsonArray("rules") {
                    addJsonObject {
                        put("freq", "MONTHLY")
                        put("count", 2)
                    }
                }
            }
        assertTrue(snapshot(e).agenda(day.plusMonths(2), 30).entries.isEmpty())
    }

    @Test fun daylightSaving() {
        val ny = ZoneId.of("America/New_York")
        for (date in listOf(LocalDate.of(2026, 3, 7), LocalDate.of(2026, 10, 31))) {
            val start = date.start(ny) + hour * 9
            val e = row(start = start) { put("timeZone", ny.id) }
            val items = CalendarSnapshot(me, listOf(cal()), listOf(e), ny).agenda(date, 2).entries
            assertEquals(listOf(9, 9), items.map { it.start.local(ny).hour })
            assertNotEquals(DAY, items[1].start - items[0].start)
        }
    }

    @Test fun additionsExclusionsAndDuplicateRules() {
        val e =
            row {
                putJsonArray("exdate") { add(at) }
                putJsonArray("rdate") {
                    add(at)
                    add(at + hour)
                    add(at + DAY)
                }
            }
        assertEquals(listOf(at + hour, at + DAY), snapshot(e).agenda(day, 2).entries.map { it.start })
    }

    @Test fun overlapAndTouching() {
        val a =
            snapshot(
                row(EVENT),
                row(EVENT, "b", at + hour / 2),
                row(EVENT, "c", at + hour),
                row(EVENT, "d", at + 2 * hour),
            )
        val layout = layout(a.agenda(day).entries)
        assertEquals(listOf(0, 1, 0, 0), layout.map { it.column })
        assertEquals(listOf(2, 2, 2, 1), layout.map { it.columns })
    }

    @Test fun midnightAndHalfOpen() {
        val midnight = day.start(zone)
        val a =
            snapshot(
                row(start = midnight - hour / 2),
                row(EVENT, "b", midnight + DAY),
                row(EVENT, "c", midnight - hour),
            )
        assertEquals(listOf(midnight - hour / 2, midnight + DAY - hour / 2), a.agenda(day).entries.map { it.start })
    }

    @Test fun privacy() {
        val a =
            snapshot(
                row(EVENT) { put("user", "stranger") },
                row(EVENT, "b") {
                    put("visibility", "freeBusy")
                    put("user", "stranger")
                },
            )
        val item = a.agenda(day).entries.single()
        assertEquals("Busy", item.title)
        assertTrue(item.location.isBlank() && item.reminders.isEmpty())
        assertFalse(item.editable)
        assertThrows(IllegalArgumentException::class.java) { a.revise(item, null) }
    }

    @Test fun readOnlyAndStale() {
        val a = snapshot(row())
        val m = a.agenda(day).entries.single()
        val readOnly =
            CalendarSnapshot(Identity("space", "user", "p2", emptySet(), false), listOf(cal()), listOf(row()), zone)
        assertFalse(
            readOnly
                .agenda(day)
                .entries
                .single()
                .editable,
        )
        assertFalse(
            snapshot(row { put("access", "reader") })
                .agenda(day)
                .entries
                .single()
                .editable,
        )
        assertThrows(IllegalArgumentException::class.java) { snapshot(row()).revise(m, null) }
    }

    @Test fun instanceTxAndSeries() {
        val a = snapshot(row())
        val m = a.agenda(day.plusDays(1)).entries.single()
        val moved = a.revise(m, EventDraft("New", m.start + hour, m.end + hour, reminders = listOf(300000))).tx
        assertEquals(INSTANCE, moved.text("objectClass"))
        assertEquals("parent", moved.text("attachedTo"))
        val attr = moved.getValue("attributes").jsonObject
        assertEquals("abc", attr.text("recurringEventId"))
        assertEquals(m.start, attr.number("originalStartTime"))
        assertEquals(m.start + hour, attr.number("date"))
        assertEquals(listOf(300000L), attr.times("reminders"))
        assertTrue(
            a
                .revise(m, null)
                .tx
                .getValue("attributes")
                .jsonObject
                .flag("isCancelled"),
        )
        val all = a.revise(m, EventDraft("New", m.start, m.end), true).tx
        assertEquals("a", all.text("objectId"))
        assertFalse("date" in all.getValue("operations").jsonObject)
    }

    @Test fun storedExceptionIsUpdated() {
        val a = snapshot(row(), row(INSTANCE, "changed", at + hour))
        val tx = a.revise(a.agenda(day).entries.single(), null).tx
        assertEquals("changed", tx.text("objectId"))
        assertEquals("core:class:TxUpdateDoc", tx.text("_class"))
    }

    @Test fun allDayRoundTrip() {
        for (z in listOf(zone, ZoneId.of("America/New_York"))) {
            val local = LocalDate.of(2026, 3, 8)
            val a = CalendarSnapshot(me, listOf(cal()), emptyList(), z)
            val d =
                EventDraft("Holiday", local.start(z), local.plusDays(1).start(z), true, frequency = Frequency.YEARLY)
            val attr =
                a
                    .create("c", d)
                    .tx
                    .getValue("attributes")
                    .jsonObject
            assertEquals(local.start(ZoneOffset.UTC), attr.time("date"))
            val e = JsonObject(row() + attr)
            val restored = CalendarSnapshot(me, listOf(cal()), listOf(e), z)
            val m = restored.agenda(local).entries.single()
            assertEquals(d.start, m.start)
            assertEquals(d.end, m.end)
            assertTrue(restored.agenda(local.plusDays(1)).entries.isEmpty())
        }
    }

    @Test fun invalidRulesAreIsolated() {
        val a =
            snapshot(
                row {
                    putJsonArray("rules") {
                        addJsonObject {
                            put("freq", "DAILY")
                            put("interval", 0)
                        }
                    }
                },
                row(EVENT, "b"),
            )
        assertEquals(1, a.agenda(day).invalidRecords)
        assertEquals(1, a.agenda(day).entries.size)
    }
}
