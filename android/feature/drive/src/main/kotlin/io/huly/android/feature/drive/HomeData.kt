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

internal const val EVENT = "calendar:class:Event"
private const val INBOX = "notification:class:InboxNotification"
internal const val MAX_ROWS = 4
private const val FRONT = "io.huly.android.MainActivity"
private const val ITEM = "item"
private const val TYPE = "type"
private const val MAX_ID = 512
internal const val LABEL_LIMIT = 110

enum class HomeAction(
    val label: String,
) {
    Capture("Quick capture"),
    Assigned("My issues"),
    Unread("Unread inbox"),
    Schedule("Today’s schedule"),
    ;

    internal val action get() = "io.huly.android.home.$name"
}

internal data class HomeRow(
    val id: String,
    val title: String,
    val type: String,
)

internal data class WidgetData(
    val subtitle: String,
    val rows: PersistentList<HomeRow> = persistentListOf(),
)

internal fun homeIntent(
    context: Context,
    route: HomeAction,
    row: HomeRow? = null,
) = if (route == HomeAction.Capture) {
    captureIntent(context)
} else {
    Intent(route.action)
        .setClassName(context, FRONT)
        .putExtra(ITEM, row?.id)
        .putExtra(TYPE, row?.type)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

fun Intent.homeAction() = HomeAction.entries.firstOrNull { it.action == action }

fun Intent.homeRecord(): Query? {
    val id = getStringExtra(ITEM).orEmpty()
    val type = getStringExtra(TYPE)
    val permitted =
        when (homeAction()) {
            HomeAction.Schedule -> setOf(EVENT, "calendar:class:ReccuringEvent", "calendar:class:ReccuringInstance")
            HomeAction.Assigned -> setOf(ISSUE)
            else -> emptySet()
        }
    val valid = id.isNotBlank() && id.length <= MAX_ID
    return if (type != null && type in permitted && valid) {
        match(type, "_id", id)
    } else {
        null
    }
}

internal fun unreadQuery(account: String): Query {
    val filter = JSONObject().put("user", account).put("archived", false).put("isViewed", false)
    return Query(INBOX, filter.toString(), """{"sort":{"modifiedOn":-1},"limit":4}""")
}

internal fun Engine.localRows(request: Query) = records(query(request.type, request.filter, request.options))

private fun Engine.assigned(account: String): PersistentList<Record> {
    val person =
        localRows(match("contact:class:Person", "personUuid", account)).firstOrNull() ?: return persistentListOf()
    return localRows(match(ISSUE, "assignee", person.id).copy(options = """{"sort":{"modifiedOn":-1},"limit":4}"""))
}

private fun Record.label(route: HomeAction): HomeRow {
    val label =
        when {
            route == HomeAction.Unread && title == id -> "Unread notification"
            route == HomeAction.Assigned -> (attr("identifier") + " " + title).trim()
            else -> title
        }
    return HomeRow(id, label.take(LABEL_LIMIT), type)
}

internal fun Context.widgetData(route: HomeAction): WidgetData {
    val prompt = WidgetData("Select a workspace for widgets in Huly.")
    val accounts = Accounts(applicationContext)
    val (profile, space) = widgetTarget(accounts) ?: return prompt
    val zone = ZoneId.systemDefault()
    val rows =
        accounts.local(profile, space).use { db ->
            when (route) {
                HomeAction.Assigned -> db.assigned(profile.account).map { it.label(route) }.toPersistentList()
                HomeAction.Unread ->
                    db
                        .localRows(
                            unreadQuery(profile.account),
                        ).map { it.label(route) }
                        .toPersistentList()
                HomeAction.Schedule -> db.schedule(space.id, profile.account, zone)
                HomeAction.Capture -> error("Capture is a tile")
            }
        }
    val current = widgetScope() == scope(profile.id, space.id)
    return if (current) WidgetData(space.title + " · Cached", rows) else WidgetData("Open Huly")
}
