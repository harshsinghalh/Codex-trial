// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h820dp")
class PlannerScreenTest {
    @get:Rule val ui = createComposeRule()

    @Test fun tappingATaskAndTimeRequiresConfirmation() {
        val queue = planner(assignment())
        val requests = mutableListOf<Booking>()
        val day = LocalDate.of(2026, 6, 2)
        ui.setContent {
            MaterialTheme {
                Schedule(queue, day.toEpochDay(), false) { requests.add(it) }
            }
        }
        ui.onNodeWithText("Choose a time").assertIsNotEnabled()
        ui.onNodeWithText("09:00").performClick()
        val submit = ui.onNodeWithText("Schedule at 09:00")
        submit.assertIsNotEnabled()
        ui.onNodeWithText("Design review", substring = true).performClick()
        ui.runOnIdle { assertTrue(requests.isEmpty()) }
        submit.assertIsEnabled().performClick()
        ui.runOnIdle {
            val request = requests.single()
            assertEquals("issue", request.item.id)
            assertEquals("owner", request.source)
            assertEquals(day.start(queue.calendar.zone) + 18 * HALF_HOUR, request.start)
        }
    }
}
