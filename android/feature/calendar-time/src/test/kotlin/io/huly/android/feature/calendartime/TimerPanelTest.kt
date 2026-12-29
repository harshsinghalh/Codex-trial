// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import io.huly.android.core.work.FocusSession
import io.huly.android.core.work.TimeTarget
import io.huly.android.core.work.TimerOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TimerPanelTest {
    @get:Rule val compose = createComposeRule()
    private val owner = TimerOwner("server", "workspace", "account")
    private val target = TimeTarget(owner, "issue", "project", "ENG-34", "social", "employee")
    private val sample = FocusSession(target, 123456, elapsed = 1_800_000)

    @Test fun decimalHoursAndOptionalDescriptionRequireExplicitSave() {
        var sent: String? = null
        compose.setContent { MaterialTheme { TimerPanel(sample, true, false, {}, {}, {}) { sent = it } } }
        compose.onNodeWithText("00:30:00").assertExists()
        compose.onNodeWithText("Report 0.5 h").assertExists()
        compose.onNode(hasSetTextAction()).performTextInput("Review notes")
        compose.runOnIdle { assertNull(sent) }
        compose.onNodeWithText("Log time").performClick()
        compose.runOnIdle { assertEquals("Review notes", sent) }
        assertEquals("25:00:01", displayDuration(90_001_000))
    }

    @Test fun discardNeedsConfirmationAndCannotCreateAShortReport() {
        var deleted = false
        compose.setContent {
            MaterialTheme { TimerPanel(sample.copy(elapsed = 2400), true, false, {}, {}, { deleted = true }) {} }
        }
        compose.onNodeWithText("Log time").assertIsNotEnabled()
        compose.onNodeWithText("Discard").performClick()
        compose.onNodeWithText("Keep").performClick()
        compose.runOnIdle { assertFalse(deleted) }
        compose.onNodeWithText("Discard").performClick()
        compose.onNodeWithText("Remove timer").performClick()
        compose.runOnIdle { assertTrue(deleted) }
    }

    @Test fun interruptedReportCannotBeResumedOrSubmittedUnderReadOnlyAccess() {
        val prepared = sample.prepare("Original", 123457)
        compose.setContent { MaterialTheme { TimerPanel(prepared, false, false, {}, {}, {}) {} } }
        compose.onNodeWithText("Original").assertExists()
        compose.onNodeWithText("Retry save").assertIsNotEnabled()
        compose.onNodeWithText("Resume").assertDoesNotExist()
        compose.onNodeWithText("Discard").performClick()
        compose.onNodeWithText("Remove this timer? A queued report will still sync.").assertExists()
    }
}
