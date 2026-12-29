// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.inbox

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.Record
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InboxTest {
    @get:Rule val compose = createComposeRule()
    private val item =
        Record(
            "n",
            "notification:class:MentionInboxNotification",
            "Review",
            """{"user":"reader","space":"personal","objectId":"a","objectClass":"tracker:class:Issue"}""",
        ).notice()

    @Test fun pushTargetsMustBelongToTheSelectedAccount() {
        assertEquals(item.target, item.row.notificationTarget("reader"))
        assertTrue(runCatching { item.row.notificationTarget("another") }.isFailure)
    }

    @Test fun mentionArchiveAndSnooze() {
        assertTrue(item.visible(Scope.Mentions, false))
        assertTrue(item.visible(Scope.Unread, false))
        assertTrue(!item.visible(Scope.Unread, true))
        assertTrue(item.visible(Scope.Snoozed, true))
        val tx = JSONObject(item.change(Decision.Archive).envelope("actor")).getJSONObject("operations")
        assertTrue(tx.getBoolean("archived"))
        assertTrue(tx.getBoolean("isViewed"))
        assertEquals("a", JSONObject(requireNotNull(item.target).filter).getString("_id"))
    }

    @Test fun notificationActionsAreAccessible() {
        val events = mutableListOf<Decision>()
        compose.setContent { HulyTheme { NoticeCard(item, false, true, {}, { events.add(it) }) } }
        compose.onNodeWithText("Read").performClick()
        compose.onNodeWithText("Archive").performClick()
        compose.runOnIdle { assertEquals(listOf(Decision.Read, Decision.Archive), events) }
    }
}
