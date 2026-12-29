// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

private const val FIRST_MS = -62135596800000L
private const val LAST_MS = 253402300799999L
private const val DAYS_MAX = 366
const val EVENT = "calendar:class:Event"
const val SERIES = "calendar:class:ReccuringEvent"
const val INSTANCE = "calendar:class:ReccuringInstance"
const val CALENDAR = "calendar:class:Calendar"
internal const val DAY = 86400000L
internal val writers = setOf("owner", "writer")

@Immutable
class Identity(
    val workspace: String,
    val account: String,
    val primary: String,
    aliases: Set<String>,
    val writable: Boolean,
) {
    val socialIds = (aliases + primary).toPersistentSet()

    init {
        require(workspace.isNotBlank() && account.isNotBlank() && primary.isNotBlank())
    }
}

data class CalendarChoice(
    val id: String,
    val label: String,
)

data class Slot(
    val calendar: String,
    val seriesOrId: String,
    val original: Long,
)

internal class Revision

/** Only display-safe fields cross into Compose and the home-screen schedule. */
@Immutable
class Meeting internal constructor(
    val slot: Slot,
    val type: String,
    val start: Long,
    val end: Long,
    val title: String,
    val location: String,
    val allDay: Boolean,
    val editable: Boolean,
    val recurring: Boolean,
    val override: Boolean,
    reminders: List<Long>,
    val busyOnly: Boolean,
    internal val revision: Revision,
    guests: List<String> = emptyList(),
) {
    val reminders = reminders.toPersistentList()
    val guests = guests.toPersistentList()
}

class Agenda(
    entries: List<Meeting>,
    val invalidRecords: Int,
) {
    val entries = entries.toPersistentList()
}

internal fun JsonObject.id() = requireNotNull(text("_id"))

internal fun JsonObject.kind() = requireNotNull(text("_class"))

internal fun JsonObject.required(key: String) = requireNotNull(text(key))

internal fun JsonObject.time(key: String) =
    requireNotNull(number(key)).also {
        require(it in FIRST_MS..LAST_MS)
    }

// JsonObject can wrap a caller-owned mutable map. Copy nested rule and guest data as well.
private fun JsonElement.frozen(): JsonElement =
    when (this) {
        is JsonObject -> snapshotCopy()
        is JsonArray -> JsonArray(map { it.frozen() }.toPersistentList())
        is JsonPrimitive -> this
    }

private fun JsonObject.snapshotCopy(): JsonObject = JsonObject(mapValues { it.value.frozen() }.toPersistentMap())

@Immutable
private class CalendarIndex(
    calendars: List<JsonObject>,
    events: List<JsonObject>,
) {
    val sources =
        calendars
            .filter {
                it.text("_id") != null && it.text("_class") in setOf(CALENDAR, "calendar:class:ExternalCalendar") &&
                    (it["hidden"] == null || it["hidden"] == JsonPrimitive(false))
            }.associateBy({ it.id() }, { it.snapshotCopy() })
    val records =
        events
            .filter { it.text("calendar") in sources && it.text("_id") != null }
            .groupBy { it.id() }
            .values
            .map { group -> group.maxBy { it.number("modifiedOn") ?: 0 }.snapshotCopy() }
    private val byId = records.associateBy { it.id() }

    fun exceptionKey(e: JsonObject): Slot? {
        if (e.kind() != INSTANCE) return null
        return Slot(e.required("calendar"), e.required("recurringEventId"), e.time("originalStartTime"))
    }

    val overrides =
        records
            .mapNotNull { row ->
                runCatching { exceptionKey(row) }.getOrNull()?.let { it to row }
            }.groupBy({ it.first }, { it.second })
            .mapValues { (_, values) ->
                values.maxWith(
                    compareBy<JsonObject>({ it.number("modifiedOn") ?: 0 }, { it.flag("isCancelled") }, { it.id() }),
                )
            }
    private val bases =
        records
            .filter { it.text("_class") == SERIES && it.text("eventId") != null }
            .groupBy { it.required("calendar") to it.required("eventId") }
            .mapValues { (_, rows) -> rows.maxBy { it.number("modifiedOn") ?: 0 } }

    internal fun record(slot: Slot) =
        overrides[slot] ?: bases[slot.calendar to slot.seriesOrId]
            ?: byId[slot.seriesOrId]?.takeIf {
                it.text("calendar") == slot.calendar &&
                    it.text("_class") in setOf(EVENT, WORK_SLOT)
            }

    fun active(
        event: JsonObject,
        calendar: String,
        exception: Slot?,
    ): Boolean {
        if (event.flag("isCancelled")) return false
        return when (event.kind()) {
            SERIES -> bases[calendar to event.required("eventId")] === event
            INSTANCE -> overrides[exception] === event
            else -> event.kind() == EVENT || event.kind() == WORK_SLOT
        }
    }
}

/** Construct one snapshot per account and workspace. Replace on each change to prevent stale writes. */
@Immutable
class CalendarSnapshot(
    internal val actor: Identity,
    calendars: List<JsonObject>,
    events: List<JsonObject>,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    internal val revision = Revision()
    private val zoneId = zone.id
    val zone: ZoneId get() = ZoneId.of(zoneId)
    private val index = CalendarIndex(calendars, events)
    val choices =
        index.sources.values
            .filter {
                actor.writable && it.text("user") in actor.socialIds && it.text("access") in writers
            }.map { CalendarChoice(it.id(), it.text("name") ?: "My calendar") }
            .sortedBy { it.label }
            .toPersistentList()

    internal fun record(slot: Slot) = index.record(slot)

    internal fun canEdit(e: JsonObject) =
        actor.writable && e.text("createdBy") != null &&
            e.text("user") in actor.socialIds && e.text("access") in writers &&
            choices.any { it.id == e.text("calendar") }

    private fun expand(
        e: JsonObject,
        lower: LocalDate,
        upper: LocalDate,
    ): List<Meeting> {
        val cal = index.sources.getValue(e.required("calendar"))
        val id = cal.id()
        val exception = index.exceptionKey(e)
        val mine = e.text("user") in actor.socialIds && e.text("createdBy") != null
        val visibility = e.text("visibility") ?: cal.text("visibility")
        val hidden = !mine && visibility !in setOf("public", "freeBusy")
        if (hidden || !index.active(e, id, exception)) return emptyList()
        val busy =
            (!mine && visibility != "public") || cal.text("access") == "freeBusyReader" ||
                e.text("access") == "freeBusyReader"
        val allDay = e.flag("allDay")
        val origin = e.time("date")
        val duration = e.time("dueDate") - origin
        require(duration > 0)
        val range = CalendarRange(lower, upper, zone, allDay)
        val series = e.kind() == SERIES
        val parent = if (series) e.required("eventId") else e.id()
        return range.occurrences(e, origin, duration).mapNotNull { raw ->
            val slot = exception ?: Slot(id, parent, raw)
            val (start, end) = range.visible(raw, duration)
            val superseded = series && slot in index.overrides
            if (superseded || !range.overlaps(start, end)) {
                null
            } else {
                meeting(e, slot, start, end, busy)
            }
        }
    }

    private fun meeting(
        e: JsonObject,
        slot: Slot,
        start: Long,
        end: Long,
        busy: Boolean,
    ): Meeting {
        val guests = if (busy) emptyList() else e.array("externalParticipants").map { it.jsonPrimitive.content }
        val reminders = if (busy) emptyList() else e.times("reminders").filter { it >= 0 }
        return Meeting(
            slot,
            e.kind(),
            start,
            end,
            if (busy) "Busy" else e.text("title") ?: "Untitled event",
            if (busy) "" else e.text("location").orEmpty(),
            e.flag("allDay"),
            !busy && canEdit(e),
            e.kind() == SERIES || e.kind() == INSTANCE,
            e.kind() == INSTANCE,
            reminders,
            busy,
            revision,
            guests,
        )
    }

    fun agenda(
        date: LocalDate,
        days: Int = 1,
    ): Agenda {
        require(days in 1..DAYS_MAX)
        val end = date.plusDays(days.toLong())
        val entries = mutableListOf<Meeting>()
        var skipped = 0
        for (e in index.records) {
            try {
                entries += expand(e, date, end)
            } catch (_: IllegalArgumentException) {
                skipped++
            } catch (_: IllegalStateException) {
                skipped++
            } catch (_: java.time.DateTimeException) {
                skipped++
            }
        }
        return Agenda(entries.sortedWith(compareBy({ !it.allDay }, { it.start }, { it.end }, { it.title })), skipped)
    }
}

@Immutable
private class CalendarRange(
    first: LocalDate,
    after: LocalDate,
    val zone: ZoneId,
    val allDay: Boolean,
) {
    private val lower = first.start(zone)
    private val upper = after.start(zone)
    private val from = if (allDay) first.start(ZoneOffset.UTC) else lower
    private val until = if (allDay) after.start(ZoneOffset.UTC) else upper

    fun overlaps(
        start: Long,
        end: Long,
    ) = end > lower && start < upper

    fun occurrences(
        e: JsonObject,
        start: Long,
        duration: Long,
    ): Set<Long> {
        if (e.kind() != SERIES) return setOf(start)
        val local = if (allDay) ZoneOffset.UTC else e.text("timeZone")?.let(ZoneId::of) ?: zone
        return buildSet {
            for (rule in e.array("rules")) {
                addAll(Recurrence(rule.jsonObject).between(start, from - duration, until, local))
            }
            addAll(e.times("rdate").filter { it > from - duration && it < until })
            removeAll(e.times("exdate").toSet())
        }
    }

    fun visible(
        raw: Long,
        duration: Long,
    ): Pair<Long, Long> {
        if (!allDay) return raw to raw + duration
        val first = raw.local(ZoneOffset.UTC).toLocalDate().start(zone)
        val end =
            (raw + duration - 1)
                .local(ZoneOffset.UTC)
                .toLocalDate()
                .plusDays(1)
                .start(zone)
        return first to end
    }
}

/** A group of overlapping appointments shares a width. Adjacent intervals may reuse a column. */
data class Placement(
    val item: Meeting,
    val column: Int,
    val columns: Int,
)

fun layout(items: List<Meeting>): List<Placement> =
    buildList {
        val group = mutableListOf<Pair<Meeting, Int>>()
        val ends = mutableListOf<Long>()

        fun flush() {
            group.forEach { (item, col) -> add(Placement(item, col, ends.size)) }
            group.clear()
            ends.clear()
        }
        for (m in items.filterNot { it.allDay }.sortedBy { it.start }) {
            if (ends.all { it <= m.start }) flush()
            val col = ends.indexOfFirst { it <= m.start }.let { if (it < 0) ends.size else it }
            if (col == ends.size) ends.add(m.end) else ends[col] = m.end
            group += m to col
        }
        flush()
    }
