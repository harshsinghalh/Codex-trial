// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.inbox

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.BlockedEdit
import io.huly.android.core.enginebridge.SyncConflict
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConflictReviewTest {
    @get:Rule val ui = createComposeRule()
    private val connected = mutableStateOf(true)
    private val requests = mutableListOf<String>()
    private val edits = persistentListOf(BlockedEdit("issue", "Update Issue", "title = Revised"))
    private val conflict = mutableStateOf(SyncConflict("first", edits))

    private fun review() {
        ui.setContent {
            HulyTheme {
                ConflictReview(conflict.value, connected.value, busy = false) { requests.add(it) }
            }
        }
        ui.onNodeWithText("Review").performClick()
    }

    @Test fun disconnectDisablesDiscardAndKeepingMakesNoRequest() {
        review()
        ui.runOnIdle { connected.value = false }
        ui.onNodeWithText("Discard local edits").assertIsNotEnabled()
        ui.onNodeWithText("Keep queued").performClick()
        ui.onNodeWithText("Review queued changes").assertDoesNotExist()
        assertTrue(requests.isEmpty())
    }

    @Test fun resolutionRequiresAReviewOfTheCurrentTransaction() {
        review()
        ui.runOnIdle { conflict.value = SyncConflict("second", edits) }
        ui.onNodeWithText("Discard local edits").assertDoesNotExist()
        ui.onNodeWithText("Review").performClick()
        ui.onNodeWithText("Discard local edits").performClick()
        ui.runOnIdle { assertEquals(listOf("second"), requests) }
    }
}
