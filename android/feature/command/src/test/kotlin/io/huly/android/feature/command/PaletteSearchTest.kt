// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.command

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
class PaletteSearchTest {
    @get:Rule val ui = createComposeRule()
    private val offline = mutableStateOf(false)
    private val latest = Record("item", "tracker:class:Issue", "Pending change", "{}")
    private val old = latest.copy(title = "Server copy")
    private val field get() = ui.onNode(hasSetTextAction())
    private var selected: Choice? = null
    private var dismissed = false

    private fun show(
        local: Search,
        remote: Search,
    ) {
        ui.setContent {
            HulyTheme {
                PaletteContent(offline.value, local, remote, { dismissed = true }) { selected = it }
            }
        }
    }

    private fun serverDelay() {
        ui.mainClock.advanceTimeBy(400)
        ui.waitForIdle()
    }

    @Test fun emptyRemoteCannotHideAnUnfinishedLocalSearch() {
        val pending = CompletableDeferred<PersistentList<Record>>()
        show({ pending.await() }, { persistentListOf() })
        field.performTextInput("pending")
        serverDelay()
        ui.onNodeWithText("Searching this device…").assertExists()
        ui.onNodeWithText("No matches").assertDoesNotExist()
        ui.runOnIdle { pending.complete(persistentListOf(latest)) }
        ui.onNodeWithText("Pending change").assertExists()
        ui.onNodeWithText("No matches").assertDoesNotExist()
    }

    @Test fun switchingOfflineEvictsServerRowsAndBlocksNewRequests() {
        val requests = mutableListOf<String>()
        show({ persistentListOf() }, {
            requests.add(it)
            persistentListOf(old)
        })
        field.performTextInput("server")
        serverDelay()
        ui.onNodeWithText("Server copy").assertExists()
        ui.runOnIdle { offline.value = true }
        ui.onNodeWithText("Server copy").assertDoesNotExist()
        field.performTextReplacement("elsewhere")
        serverDelay()
        ui.onNodeWithText("No local matches").assertExists()
        ui.runOnIdle {
            assertEquals(listOf("server"), requests)
            offline.value = false
        }
        serverDelay()
        ui.runOnIdle { assertEquals(listOf("server", "elsewhere"), requests) }
    }

    @Test fun staleQueryCannotReplaceNewerHits() {
        val pending = CompletableDeferred<PersistentList<Record>>()
        show({ if (it == "first") pending.await() else persistentListOf(latest) }, { persistentListOf() })
        field.performTextInput("first")
        ui.waitForIdle()
        field.performTextReplacement("second")
        ui.runOnIdle { pending.complete(persistentListOf(old)) }
        serverDelay()
        ui.onNodeWithText("Pending change").assertExists()
        ui.onNodeWithText("Server copy").assertDoesNotExist()
    }

    @Test fun keyboardChoiceTracksRecordIdentityAcrossReordering() {
        val pending = CompletableDeferred<PersistentList<Record>>()
        show({ pending.await() }, { persistentListOf(old) })
        field.performTextInput("change")
        serverDelay()
        field.performKeyInput { pressKey(Key.DirectionDown) }
        ui.onNodeWithText("Server copy").assertIsSelected()
        ui.runOnIdle { pending.complete(persistentListOf(latest.copy(id = "other", title = "Earlier"), latest)) }
        ui.onNodeWithText("Pending change").assertIsSelected()
        ui.onNodeWithText("Server copy").assertDoesNotExist()
        field.performKeyInput { pressKey(Key.Enter) }
        ui.runOnIdle { assertEquals(Choice.Hit(latest), selected) }
        field.performKeyInput { pressKey(Key.Escape) }
        ui.runOnIdle { assertTrue(dismissed) }
    }

    @Test fun shortcutsAndRecordIdsDoNotCollide() {
        val collision = latest.copy(id = "action.Timer")
        val rows = choices("timer", persistentListOf(collision))
        assertEquals(2, rows.map { it.key }.distinct().size)
        val last = rows.move(null, Key.DirectionUp)
        assertEquals(Choice.Hit(collision).key, last)
        assertEquals(Choice.Shortcut(QuickAction.Timer).key, rows.move(last, Key.DirectionDown))
        assertEquals(null, choices("xzy", persistentListOf()).move(null, Key.DirectionDown))
    }

    @Test fun remoteFailureLeavesLocalResultsAvailable() {
        show({ persistentListOf(latest) }, { throw IOException("Disconnected") })
        field.performTextInput("pending")
        serverDelay()
        ui.onNodeWithText("Server unavailable · Local results only").assertExists()
        ui.onNodeWithText("Pending change").assertExists()
        ui.onNodeWithText("No matches").assertDoesNotExist()
    }

    @Test fun matchingShortcutIsAnAvailableResult() {
        show({ persistentListOf() }, { persistentListOf() })
        field.performTextInput("timer")
        serverDelay()
        ui.onNodeWithText("No matches").assertDoesNotExist()
        field.performKeyInput {
            pressKey(Key.DirectionDown)
            pressKey(Key.Enter)
        }
        ui.runOnIdle { assertEquals(Choice.Shortcut(QuickAction.Timer), selected) }
    }

    @Test fun arrowUpRevealsTheLastResultWithLargeRtlText() {
        val hits = (1..24).map { latest.copy(id = "$it", title = "مستند $it") }.toPersistentList()
        ui.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, 2f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                HulyTheme {
                    PaletteContent(
                        true,
                        { hits },
                        { error("Offline search contacted the server") },
                        {},
                    ) { selected = it }
                }
            }
        }
        field.performTextInput("مستند")
        ui.waitForIdle()
        field.performKeyInput { pressKey(Key.DirectionUp) }
        ui.onNodeWithText(hits.last().title).assertIsDisplayed().assertIsSelected()
        field.performKeyInput { pressKey(Key.Enter) }
        ui.runOnIdle { assertEquals(Choice.Hit(hits.last()), selected) }
    }

    @Test fun failedSourcesAreNotAnEmptyResultAndANewQueryRecovers() {
        show({ if (it == "initial") throw IOException("Storage") else persistentListOf(latest) }, {
            if (it == "initial") throw IOException("Server") else persistentListOf()
        })
        field.performTextInput("initial")
        serverDelay()
        ui.onNodeWithText("Search unavailable").assertIsDisplayed()
        ui.onNodeWithText("No matches").assertDoesNotExist()
        field.performTextReplacement("pending")
        serverDelay()
        ui.onNodeWithText("Search unavailable").assertDoesNotExist()
        ui.onNodeWithText("Pending change").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w360dp-h800dp-port-mdpi")
    fun arabicShortcutIsSearchableAndInvokesTheSameAction() {
        offline.value = true
        show({ persistentListOf() }, { error("Offline search contacted the server") })
        field.performTextInput("المؤقت")
        ui.onNodeWithText("بدء المؤقت").assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(QuickAction.Timer, (selected as Choice.Shortcut).command) }
    }
}
