// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import android.content.Context
import android.content.Intent
import io.huly.android.core.enginebridge.Accounts
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.match
import io.huly.android.core.enginebridge.records
import io.huly.android.core.security.scope
import io.huly.android.core.work.captureIntent
import io.huly.android.feature.calendartime.cachedAgenda
import io.huly.android.nativebridge.Engine
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun todayQuery(
    now: Instant,
    zone: ZoneId,
): Query {
    val date = now.atZone(zone).toLocalDate()
    val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val end =
        date
            .plusDays(1)
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()
    val filter = JSONObject().put("date", JSONObject().put("\$lt", end))
    filter.put("dueDate", JSONObject().put("\$gt", start))
    return Query(EVENT, filter.toString(), """{"sort":{"date":1},"limit":500}""")
}

internal fun scheduleRows(
    rows: PersistentList<Record>,
    zone: ZoneId,
): PersistentList<HomeRow> {
    val formatter = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
    return rows
        .mapNotNull { event ->
            val raw = JSONObject(event.json)
            val time =
                if (raw.optBoolean(
                        "allDay",
                    )
                ) {
                    "All day"
                } else {
                    formatter.format(Instant.ofEpochMilli(raw.getLong("date")))
                }
            val masked = raw.optString("access") == "freeBusyReader"
            val title = if (masked) "Busy" else event.title.take(LABEL_LIMIT)
            if (raw.optBoolean("isCancelled")) {
                null
            } else {
                HomeRow(if (masked) "" else event.id, "$time · $title", event.type)
            }
        }.take(MAX_ROWS)
        .toPersistentList()
}

internal fun Engine.schedule(
    space: String,
    account: String,
    zone: ZoneId,
): PersistentList<HomeRow> {
    val now = Instant.now()
    val day = now.atZone(zone).toLocalDate()
    val calendar = cachedAgenda(space, account, day, zone)
    if (calendar == null) {
        val local =
            localRows(todayQuery(now, zone)).filter { row ->
                val raw = JSONObject(row.json)
                raw.optString("visibility") == "public" && raw.optString("access") == "freeBusyReader"
            }
        return scheduleRows(local.toPersistentList(), zone)
    }
    val formatter = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
    return calendar.entries
        .take(MAX_ROWS)
        .map { item ->
            val time = if (item.allDay) "All day" else formatter.format(Instant.ofEpochMilli(item.start))
            val target = if (item.busyOnly || item.type != EVENT) "" else item.slot.seriesOrId
            HomeRow(target, time + " · " + item.title.take(LABEL_LIMIT), EVENT)
        }.toPersistentList()
}
