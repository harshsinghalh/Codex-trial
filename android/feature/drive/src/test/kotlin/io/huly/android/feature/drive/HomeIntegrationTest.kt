// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeIntegrationTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @After fun reset() {
        context.appearance
            .edit()
            .clear()
            .apply()
    }

    @Test fun titleVisibilityRequiresAnOptInAndAnUnlockedWorkspace() {
        assertNull(context.widgetScope())
        context.appearance
            .edit()
            .putString("widgetWorkspace", "tenant")
            .apply()
        assertEquals("tenant", context.widgetScope())
        context.appearance
            .edit()
            .putBoolean("lock", true)
            .apply()
        assertNull(context.widgetScope())
    }

    @Test fun captureUsesAnExplicitActionAndCarriesNoRecordOrUri() {
        val intent = homeIntent(context, HomeAction.Capture)
        assertEquals("io.huly.android.MainActivity", intent.component?.className)
        assertEquals(context.packageName, intent.component?.packageName)
        assertEquals(HomeAction.Capture, intent.homeAction())
        assertNull(intent.homeRecord())
        assertNull(intent.data)
        assertNull(Intent(Intent.ACTION_VIEW).homeAction())
    }

    @Test fun widgetRowsHaveScopedRoutesAndNeverPutTitlesIntoIntents() {
        val row = HomeRow("issue", "private title", ISSUE)
        val intent = homeIntent(context, HomeAction.Assigned, row)
        assertEquals(ISSUE, intent.homeRecord()?.type)
        assertEquals("issue", JSONObject(requireNotNull(intent.homeRecord()).filter).getString("_id"))
        assertFalse(intent.toUri(0).contains("private"))
        assertNull(homeIntent(context, HomeAction.Schedule, row).homeRecord())
        assertNull(homeIntent(context, HomeAction.Assigned, row.copy(id = "a".repeat(513))).homeRecord())
        assertNull(homeIntent(context, HomeAction.Unread, row).homeRecord())
    }

    @Test fun unreadFilterIsPerAccountAndExcludesArchivedAndViewed() {
        val filter = JSONObject(unreadQuery("account").filter)
        assertEquals("account", filter.getString("user"))
        assertFalse(filter.getBoolean("isViewed"))
        assertFalse(filter.getBoolean("archived"))
    }

    @Test fun dayBoundsFollowTheLocalCalendarAcrossDst() {
        val zone = ZoneId.of("America/New_York")
        val days = mapOf("2026-03-08" to 23L, "2026-11-01" to 25L, "2026-10-04" to 24L)
        days.forEach { (day, hours) ->
            val query = todayQuery(Instant.parse(day + "T12:00:00Z"), zone)
            val filter = JSONObject(query.filter)
            val start = filter.getJSONObject("dueDate").getLong("\$gt")
            val end = filter.getJSONObject("date").getLong("\$lt")
            assertEquals(hours * 3600000, end - start)
            assertEquals(
                day,
                Instant
                    .ofEpochMilli(start)
                    .atZone(zone)
                    .toLocalDate()
                    .toString(),
            )
        }
    }

    @Test fun scheduleHidesCancelledAndRestrictedDetails() {
        val row = Record("event", "calendar:class:Event", "Private", """{"date":0,"access":"freeBusyReader"}""")
        val cancelled = row.copy(id = "two", json = """{"date":0,"isCancelled":true}""")
        val visible = row.copy(id = "three", title = "Workshop", json = """{"allDay":true}""")
        val values = scheduleRows(persistentListOf(row, cancelled, visible), ZoneId.of("Asia/Kolkata"))
        assertEquals(listOf("05:30 · Busy", "All day · Workshop"), values.map { it.title })
        assertTrue(values.none { it.title.contains("Private") })
        assertEquals(listOf("", "three"), values.map { it.id })
    }
}
