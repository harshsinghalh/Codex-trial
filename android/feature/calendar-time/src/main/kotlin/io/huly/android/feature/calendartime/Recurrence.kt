// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import org.dmfs.rfc5545.recur.InvalidRecurrenceRuleException
import org.dmfs.rfc5545.recur.RecurrenceRule
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

internal fun JsonObject.text(key: String) =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

internal fun JsonObject.number(key: String) = (get(key) as? JsonPrimitive)?.longOrNull

internal fun JsonObject.flag(key: String) = (get(key) as? JsonPrimitive)?.booleanOrNull == true

internal fun JsonObject.array(key: String): List<JsonElement> =
    when (val value = get(key)) {
        null, JsonNull -> emptyList()
        is JsonArray -> value
        else -> throw IllegalArgumentException("Expected array")
    }

internal fun JsonObject.times(key: String) = array(key).map { it.jsonPrimitive.long }

internal fun Long.local(zone: ZoneId) = Instant.ofEpochMilli(this).atZone(zone)

internal fun LocalDate.start(zone: ZoneId) = atStartOfDay(zone).toInstant().toEpochMilli()

enum class Frequency { DAILY, WEEKLY, MONTHLY, YEARLY, HOURLY, MINUTELY, SECONDLY }

internal val weekdays = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")

private const val MAX_OCCURRENCES = 200000
private const val MAX_VALUES = 366
private const val DECEMBER = 11
private const val MILLISECOND = 1000L
private val fields =
    listOf(
        "bySecond",
        "byMinute",
        "byHour",
        "byDay",
        "byMonthDay",
        "byYearDay",
        "byWeekNo",
        "byMonth",
        "bySetPos",
    )
private val ordinal = Regex("[+-]?[0-9]{0,2}(MO|TU|WE|TH|FR|SA|SU)")

/** Calendar month keys follow JavaScript's zero-based convention. RFC 5545 starts at one. */
private fun JsonObject.components(field: String): List<String> {
    val values = array(field).flatMap { it.jsonPrimitive.content.split(',') }
    require(values.size <= MAX_VALUES)
    return values.map { text ->
        when (field) {
            "byDay" -> text.also { require(ordinal.matches(it)) }
            "byMonth" -> (text.toInt().also { require(it in 0..DECEMBER) } + 1).toString()
            else -> text.toInt().toString()
        }
    }
}

private fun JsonObject.clauses(): String {
    val frequency = Frequency.valueOf(required("freq"))
    val parts = mutableListOf("FREQ=" + frequency.name)
    listOf("count", "interval").forEach { field ->
        if (field in this) {
            val value = getValue(field).jsonPrimitive.int
            require(value > 0)
            parts.add(field.uppercase() + "=" + value)
        }
    }
    text("wkst")?.let {
        require(it in weekdays)
        parts.add("WKST=" + it)
    }
    for (field in fields) {
        val list = components(field)
        if (list.isNotEmpty()) parts.add(field.uppercase() + "=" + list.joinToString(","))
    }
    return parts.joinToString(";")
}

internal class Recurrence(
    rule: JsonObject,
) {
    private val clauses = rule.clauses()
    private val end = rule.number("endDate") ?: Long.MAX_VALUE

    fun between(
        start: Long,
        from: Long,
        until: Long,
        zone: ZoneId,
    ): List<Long> {
        if (until <= start || until <= from || end < from) return emptyList()
        val rule =
            try {
                RecurrenceRule(clauses, RecurrenceRule.RfcMode.RFC5545_STRICT)
            } catch (error: InvalidRecurrenceRuleException) {
                throw IllegalArgumentException("Invalid recurrence", error)
            }
        val remainder = Math.floorMod(start, MILLISECOND)
        val iterator = rule.iterator(start - remainder, TimeZone.getTimeZone(zone))
        iterator.fastForward(from - remainder)
        val result = mutableListOf<Long>()
        while (iterator.hasNext()) {
            val next = iterator.nextMillis() + remainder
            if (next >= until || next > end) break
            if (next >= from) {
                require(result.size < MAX_OCCURRENCES)
                result.add(next)
            }
        }
        return result
    }
}
