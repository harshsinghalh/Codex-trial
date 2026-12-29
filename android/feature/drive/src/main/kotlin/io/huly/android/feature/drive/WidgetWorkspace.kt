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
import io.huly.android.nativebridge.Engine
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val WIDGET = "widgetWorkspace"
internal val Context.appearance get() = getSharedPreferences("appearance", Context.MODE_PRIVATE)

internal fun Context.widgetScope(): String? =
    if (appearance.getBoolean("lock", false)) null else appearance.getString(WIDGET, null)

fun Context.widgetTarget(accounts: Accounts): Pair<Profile, Space>? {
    val selected = widgetScope() ?: return null
    return accounts.list().firstNotNullOfOrNull { profile ->
        accounts.cached(profile).find { scope(profile.id, it.id) == selected }?.let { profile to it }
    }
}

fun Context.hideWidgets() = setWidgets(null)

internal fun Context.setWidgets(tenant: String?) {
    appearance.edit().putString(WIDGET, tenant).apply()
    scheduleWidgets()
}

fun Context.clearWidgets(
    profile: Profile,
    accounts: Accounts,
) {
    if (widgetTarget(accounts)?.first == profile) setWidgets(null)
}
