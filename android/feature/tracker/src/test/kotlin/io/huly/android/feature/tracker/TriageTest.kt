// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TriageTest {
    @get:Rule val compose = createComposeRule()
    private val ticket = issueRow.ticket()
    private val kind = Record("bug", KIND, "Bug", """{"statuses":["open","closed"]}""")
    private val lanes =
        persistentListOf(
            openLane,
            Lane("closed", "Done", persistentListOf()),
            Lane("hidden", "Hidden", persistentListOf()),
        )
    private val statuses = triageOptions(listOf(kind), lanes, ticket.kind)

    @Test fun eitherSwipeOrButtonOpensTriage() {
        var opened = 0
        compose.setContent {
            HulyTheme {
                TriageRow(ticket, false, true, { error("Selected") }, { error("Opened issue") }) { opened++ }
            }
        }
        compose.onNodeWithText(issueRow.title).performTouchInput { swipeLeft() }
        compose.onNodeWithText(issueRow.title).performTouchInput { swipeRight() }
        compose.onNodeWithText("Triage").performClick()
        compose.runOnIdle { assertEquals(3, opened) }
    }

    @Test fun saveOnePatchAfterChoosingStatusAndPriority() {
        var saved: Change? = null
        compose.setContent {
            HulyTheme {
                TriageDialog(ticket, ticket, statuses, rememberOperations(), {}) { saved = it }
            }
        }
        compose.onNodeWithText("Save changes").assertIsNotEnabled()
        compose.onNodeWithText("Status · Open").performClick()
        compose.onNodeWithText("Hidden").assertDoesNotExist()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Priority · None").performClick()
        compose.onNodeWithText("High").performClick()
        compose.runOnIdle { assertNull(saved) }
        compose.onNodeWithText("Save changes").performClick()
        compose.runOnIdle {
            val patch = JSONObject(requireNotNull(saved).body)
            assertEquals(2, patch.length())
            assertEquals("closed", patch.getString("status"))
            assertEquals(Priority.High.ordinal, patch.getInt("priority"))
        }
    }

    @Test fun unavailableIssueCannotBeEdited() {
        compose.setContent {
            HulyTheme {
                TriageDialog(ticket, null, statuses, rememberOperations(), {}) { error("Stale issue") }
            }
        }
        compose.onNodeWithText("Save changes").assertIsNotEnabled()
        compose.onNodeWithText("Status · Open").assertIsNotEnabled()
        compose.onNodeWithText("Priority · None").assertIsNotEnabled()
    }

    @Test fun validateChangesAndOnlyIncludeModifiedFields() {
        val edit = Triage(ticket)
        assertEquals(ticket, lanes.findTicket(ticket.source.id))
        assertNull(edit.change(ticket, statuses))
        assertThrows(IllegalArgumentException::class.java) { edit.copy(status = "hidden").change(ticket, statuses) }
        assertThrows(IllegalArgumentException::class.java) { edit.copy(priority = -1).change(ticket, statuses) }
        assertThrows(IllegalArgumentException::class.java) { edit.change(ticket.copy(priority = 1), statuses) }
        val patch = requireNotNull(edit.copy(priority = 1).change(ticket, statuses))
        assertEquals("""{"priority":1}""", patch.body)
    }
}
