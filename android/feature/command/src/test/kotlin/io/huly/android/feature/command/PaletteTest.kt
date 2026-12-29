// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.command

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.Record
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PaletteTest {
    @get:Rule val compose = createComposeRule()
    private val local = Record("i", "tracker:class:Issue", "My edit", "{}")

    @Test fun deduplicatesWithoutReplacingPendingEdits() {
        val merged = mergeHits(listOf(local), listOf(local.copy(title = "Older"), local.copy(id = "z")))
        assertEquals(2, merged.size)
        assertEquals(local, merged.first())
    }

    @Test fun actionsAndSearchRowsDispatchDistinctEvents() {
        var found: Record? = null
        var action: QuickAction? = null
        compose.setContent {
            HulyTheme {
                Results(choices("", mergeHits(listOf(local), emptyList())), null, Modifier) {
                    it.invoke({ record -> found = record }, { command -> action = command })
                }
            }
        }
        compose.onNodeWithText("Start timer").performClick()
        compose.runOnIdle { assertEquals(QuickAction.Timer, action) }
        compose.onNodeWithText("Open inbox").performClick()
        compose.onNodeWithText("My edit").performClick()
        compose.runOnIdle {
            assertEquals(QuickAction.Inbox, action)
            assertTrue(found == local)
        }
    }
}
