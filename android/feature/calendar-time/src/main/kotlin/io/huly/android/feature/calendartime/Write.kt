// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import androidx.compose.runtime.Immutable
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.CollectionLink
import io.huly.android.core.enginebridge.documentId
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.ZoneOffset

private const val BLOCK = 5
private const val BYTE = 8
private const val HIGH = 35
private const val MASK = 31L

internal fun eventId(seed: String = documentId()): String =
    buildString {
        val alphabet = "0123456789abcdefghijklmnopqrstuv"
        for (part in seed.chunked(BLOCK)) {
            var bits = 0L
            for (c in part.padEnd(BLOCK, '\u0000')) bits = (bits shl BYTE) or c.code.toLong()
            for (shift in HIGH downTo 0 step BLOCK) append(alphabet[((bits shr shift) and MASK).toInt()])
        }
    }

@Immutable
class Write internal constructor(
    val workspace: String,
    val account: String,
    val actor: String,
    internal val change: Change,
) {
    override fun toString() = "Calendar change"

    fun scoped(
        space: String,
        accountId: String,
        primary: String,
    ): Change {
        require(workspace == space && account == accountId && actor == primary)
        return change
    }
}

private fun Identity.change(change: Change): Write {
    require(writable && change.body != "{}" && change.id.isNotBlank() && change.space.isNotBlank())
    return Write(workspace, account, primary, change)
}

@Immutable
class EventDraft(
    val title: String,
    val start: Long,
    val end: Long,
    val allDay: Boolean = false,
    val location: String = "",
    reminders: List<Long> = emptyList(),
    val frequency: Frequency? = null,
    val count: Int? = null,
    guests: List<String>? = null,
) {
    val reminders = reminders.toPersistentList()
    val guests =
        guests
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.toPersistentList()
}

private fun CalendarSnapshot.fields(d: EventDraft): JsonObject =
    buildJsonObject {
        require(d.title.isNotBlank() && d.end > d.start && d.reminders.all { it >= 0 })
        put("title", d.title.trim())
        put("location", d.location.trim())
        put("allDay", d.allDay)
        if (d.allDay) {
            val first = d.start.local(zone).toLocalDate()
            val last = (d.end - 1).local(zone).toLocalDate()
            put("date", first.start(ZoneOffset.UTC))
            put("dueDate", last.plusDays(1).start(ZoneOffset.UTC) - 1)
        } else {
            put("date", d.start)
            put("dueDate", d.end)
        }
        d.guests?.let { emails ->
            require(
                emails.all { address ->
                    val separator = address.indexOf('@')
                    separator > 0 && separator < address.lastIndex &&
                        separator == address.lastIndexOf('@') && address.none { it.isWhitespace() || it.isISOControl() }
                },
            )
            putJsonArray("externalParticipants") { emails.forEach { add(it) } }
        }
        putJsonArray("reminders") { d.reminders.distinct().forEach { add(it) } }
    }

fun CalendarSnapshot.create(
    calendar: String,
    d: EventDraft,
    person: String? = null,
): Write {
    require(choices.any { it.id == calendar })
    val values = fields(d)
    val attributes =
        buildJsonObject {
            values.forEach { (k, v) -> put(k, v) }
            put("calendar", calendar)
            put("eventId", eventId())
            put("blockTime", !d.allDay)
            put("timeZone", zone.id)
            put("visibility", "private")
            put("access", "owner")
            put("user", actor.primary)
            put("description", """{"type":"doc","content":[{"type":"paragraph","content":[]}]}""")
            putJsonArray("participants") { if (!person.isNullOrBlank()) add(person) }
            if (d.guests == null) putJsonArray("externalParticipants") {}
            d.frequency?.let { freq ->
                put("originalStartTime", values.getValue("date"))
                putJsonArray("rdate") {}
                putJsonArray("exdate") {}
                putJsonArray("rules") {
                    addJsonObject {
                        put("freq", freq.name)
                        put("interval", 1)
                        d.count?.let {
                            require(it > 0)
                            put("count", it)
                        }
                        val start = d.start.local(zone)
                        if (freq == Frequency.WEEKLY) putJsonArray("byDay") { add(weekdays[start.dayOfWeek.value - 1]) }
                        if (freq == Frequency.MONTHLY || freq == Frequency.YEARLY) {
                            putJsonArray("byMonthDay") { add(start.dayOfMonth) }
                        }
                        if (freq == Frequency.YEARLY) putJsonArray("byMonth") { add(start.monthValue - 1) }
                    }
                }
            }
        }
    val link = CollectionLink("calendar:ids:NoAttached", EVENT, "events")
    val kind = if (d.frequency == null) EVENT else SERIES
    return actor.change(Change(documentId(), kind, "calendar:space:Calendar", attributes.toString(), true, link))
}

/** A missing draft cancels one occurrence. Series changes here affect shared metadata only. */
fun CalendarSnapshot.revise(
    m: Meeting,
    draft: EventDraft?,
    series: Boolean = false,
): Write {
    require(m.revision === revision && m.editable) { "Calendar changed" }
    val current = requireNotNull(record(m.slot))
    require(canEdit(current))
    val virtual = current.kind() == SERIES && !series
    require(!series || current.kind() == SERIES)
    val ops =
        if (draft == null) {
            require(m.recurring && !series)
            buildJsonObject { put("isCancelled", true) }
        } else {
            require(draft.frequency == null && draft.allDay == m.allDay)
            val sameTime = draft.start == m.start && draft.end == m.end
            if (series) require(sameTime)
            val updates = fields(draft).toMutableMap()
            if (sameTime) {
                updates.remove("date")
                updates.remove("dueDate")
            }
            if (!virtual) updates.entries.removeAll { (k, v) -> current[k] == v }
            JsonObject(updates)
        }
    val changes = if (virtual) exception(current, m, ops) else ops
    val link =
        CollectionLink(
            current.required("attachedTo"),
            current.required("attachedToClass"),
            current.required("collection"),
        )
    val id = if (virtual) documentId() else current.id()
    val kind = if (virtual) INSTANCE else current.kind()
    return actor.change(Change(id, kind, current.required("space"), changes.toString(), virtual, link))
}

private fun exception(
    current: JsonObject,
    m: Meeting,
    ops: JsonObject,
) = buildJsonObject {
    val inherit =
        setOf(
            "calendar",
            "title",
            "description",
            "allDay",
            "participants",
            "externalParticipants",
            "reminders",
            "location",
            "access",
            "rules",
            "exdate",
            "rdate",
            "timeZone",
            "user",
            "blockTime",
            "visibility",
        )
    current.filterKeys { it in inherit }.forEach { (k, v) -> put(k, v) }
    put("originalStartTime", m.slot.original)
    put("recurringEventId", current.required("eventId"))
    put("eventId", eventId())
    put("date", m.slot.original)
    put("dueDate", m.slot.original + current.time("dueDate") - current.time("date"))
    ops.forEach { (k, v) -> put(k, v) }
}
