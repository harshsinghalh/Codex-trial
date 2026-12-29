// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TrackerViewScreenTest {
    @get:Rule val compose = createComposeRule()
    private val empty = SavedViews("account", "p")
    private var stored: SavedViews? = null
    private var applied: IssueView? = null

    private fun dialog(views: SavedViews? = empty) {
        compose.setContent {
            HulyTheme {
                ViewDialog(
                    IssueView(),
                    projectCatalog,
                    persistentListOf(openLane),
                    views,
                    rememberOperations(),
                    {},
                    { applied = it },
                ) { next, view ->
                    stored = next
                    applied = view
                }
            }
        }
    }

    @Test fun chooseFiltersThenSave() {
        dialog()
        compose.onNodeWithText("Component · Any").performScrollTo().performClick()
        compose.onNodeWithText("Mobile").performClick()
        compose.onNodeWithText("Milestone · Any").performScrollTo().performClick()
        compose.onNodeWithText("Unassigned").performClick()
        compose.onNodeWithText("View name").performScrollTo().performTextInput("Backlog")
        compose.onNodeWithText("Save and apply").performScrollTo().performClick()
        compose.runOnIdle {
            val view = IssueView(component = "target", milestone = "")
            assertEquals(view, stored?.find("Backlog")?.view)
            assertEquals(view, applied)
        }
    }

    @Test fun applyLayoutWithoutPersisting() {
        dialog(null)
        compose.onNodeWithText("Group by · Status").performScrollTo().performClick()
        compose.onNodeWithText("Milestone").performClick()
        compose.onNodeWithText("Sort by · Rank").performScrollTo().performClick()
        compose.onNodeWithText("Due date").performClick()
        compose.onNodeWithText("Save and apply").assertDoesNotExist()
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle {
            assertEquals(IssueView(Grouping.Milestone, Ordering.Due), applied)
            assertNull(stored)
        }
    }

    @Test fun deletionRequiresExplicitConfirmation() {
        dialog(empty.save("Sprint", IssueView(priority = 1)))
        compose.onNodeWithText("Saved views").performScrollTo().performClick()
        compose.onNodeWithText("Sprint").performClick()
        compose.onNodeWithText("Priority · Urgent").assertExists()
        compose.onNodeWithText("Delete saved view").performScrollTo().performClick()
        compose.runOnIdle { assertNull(stored) }
        compose.onNodeWithText("Delete").performClick()
        compose.runOnIdle {
            assertEquals(empty, stored)
            assertNull(applied)
        }
    }

    @Test fun disabledPickersAreReadableAndCannotMutate() {
        compose.setContent {
            HulyTheme {
                PickField("Component", projectCatalog.components, "target", false) { error("Read-only") }
            }
        }
        compose.onNodeWithText("Component · Mobile").assertIsNotEnabled()
    }

    @Test fun optimisticRefreshDoesNotCancelPendingCommit() {
        val release = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        var rows by mutableStateOf<PersistentList<Record>?>(persistentListOf(issueRow))
        compose.setContent {
            HulyTheme {
                SelectionActions(rows, { error("Cleared while busy") }) { work, _ ->
                    TextButton(onClick = {
                        work.run("Failed") {
                            rows = null
                            release.await()
                            finished.complete(Unit)
                        }
                    }) { Text("Assign") }
                }
            }
        }
        compose.onNodeWithText("Assign").performClick()
        compose.onNodeWithText("Assign").assertDoesNotExist()
        compose.runOnIdle { release.complete(Unit) }
        compose.waitUntil(timeoutMillis = 5000) { finished.isCompleted }
    }

    @Test fun chooseAssigneeByNameAndApplyPersonId() {
        val directory = projectCatalog.copy(people = Options(persistentListOf(Choice("person", "Sam Lee"))))
        compose.setContent {
            HulyTheme {
                ViewDialog(
                    IssueView(),
                    directory,
                    persistentListOf(openLane),
                    empty,
                    rememberOperations(),
                    {},
                    { applied = it },
                ) { _, _ -> error("Unexpected save") }
            }
        }
        compose.onNodeWithText("Assignee · Any").performScrollTo().performClick()
        compose.onNodeWithText("Sam Lee").performClick()
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle { assertEquals("person", applied?.assignee) }
    }

    @Test fun createChoicesCanBeSetAndClearedIndependently() {
        var fields by mutableStateOf(InitialReferences())
        compose.setContent {
            HulyTheme {
                androidx.compose.foundation.layout.Column {
                    ReferenceChoices(projectCatalog, fields, true) { fields = it }
                }
            }
        }
        compose.onNodeWithText("Component · Unassigned").performClick()
        compose.onNodeWithText("Mobile").performClick()
        compose.onNodeWithText("Milestone · Unassigned").performClick()
        compose.onNodeWithText("Winter · Planned").performClick()
        compose.runOnIdle { assertEquals(InitialReferences("target", "target"), fields) }
        compose.onNodeWithText("Component · Mobile").performClick()
        compose.onNodeWithText("Unassigned").performClick()
        compose.runOnIdle { assertEquals(InitialReferences("", "target"), fields) }
    }
}
