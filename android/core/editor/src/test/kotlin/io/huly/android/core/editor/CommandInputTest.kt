// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.ConsumedCommand
import io.huly.android.core.enginebridge.EditorAction
import io.huly.android.core.enginebridge.EditorFrame
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.markup
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.flowOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CommandInputTest {
    @get:Rule val ui = createComposeRule()
    private val commits = mutableListOf<EditorAction>()
    private val requests = mutableListOf<Query>()
    private val tree =
        markup(
            """
            {"type":"doc","content":[{"key":"p","type":"paragraph","content":[
              {"key":"a","type":"text","text":""}]}]}
            """.trimIndent(),
        )
    private val frame = mutableStateOf(EditorFrame("d", tree))
    private val line get() = ui.onNodeWithTag("block-a")

    private fun mount() {
        val item = Record("i1", Resource.Issue.type, "Review", """{"title":"Review","identifier":"APP-5"}""")
        val watch: EditorWatch = { query ->
            synchronized(requests) { requests.add(query) }
            flowOf(persistentListOf(item))
        }
        ui.setContent {
            HulyTheme {
                DocumentEditor(
                    "Project",
                    frame.value,
                    { commits.add(it) },
                    { error("Unexpected link") },
                    { _, _ -> error("Unexpected image") },
                    watch,
                ) {}
            }
        }
    }

    @Test
    fun keyboardMovesWhileInputKeepsFocusAndOnlyClearsAfterTheReceipt() {
        mount()
        line.performClick().performTextInput("/head")
        line.performKeyInput { pressKey(Key.DirectionDown) }
        ui.onNodeWithText("Heading 2").assertIsSelected()
        line.performKeyInput { pressKey(Key.Enter) }
        line.assertTextEquals("/head")
        ui.runOnIdle {
            val action = commits.filterIsInstance<EditorAction.Structure>().single()
            assertEquals(2, JSONObject(action.command).getInt("level"))
            assertEquals(EditorAction.Replace("a", "/head", ""), action.clear)
            frame.value = frame.value.copy(head = 2, consumed = ConsumedCommand("a", "/head", 2))
        }
        line.assertTextEquals("")
    }

    @Test
    fun typingSurvivesTheFirstTextChild() {
        frame.value = EditorFrame("d", markup("""{"type":"doc","content":[{"key":"p","type":"paragraph"}]}"""))
        mount()
        ui.onNodeWithTag("block-p").performClick().performTextInput("/")
        val first = tree.raw.replace("\"text\":\"\"", "\"text\":\"/\"")
        ui.runOnIdle { frame.value = EditorFrame("d", markup(first), head = 1) }
        line.assertIsFocused().performTextInput("head")
        line.assertTextEquals("/head")
        line.performKeyInput { pressKey(Key.Enter) }
        ui.runOnIdle {
            assertEquals(
                EditorAction.Replace("a", "/head", ""),
                commits.filterIsInstance<EditorAction.Structure>().single().clear,
            )
        }
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w360dp-h800dp-port-mdpi")
    fun translatedSearchAndEnglishAbbreviationsResolveTheSameCommand() {
        mount()
        line.performClick().performTextInput("/عن")
        ui.onNodeWithText("عنوان ٢").assertExists()
        line.performTextReplacement("/hd2")
        ui.onNodeWithText("عنوان ٢").assertIsSelected()
        line.performKeyInput { pressKey(Key.Enter) }
        ui.runOnIdle {
            assertEquals(
                2,
                JSONObject(commits.filterIsInstance<EditorAction.Structure>().single().command).getInt("level"),
            )
        }
    }

    @Test
    fun escapeDismissesWithoutLosingTextOrInserting() {
        mount()
        line.performClick().performTextInput("/tab")
        line.performKeyInput { pressKey(Key.Escape) }
        ui.onNodeWithText("Table").assertDoesNotExist()
        line.assertTextEquals("/tab")
        ui.runOnIdle { assertTrue(commits.none { it is EditorAction.Structure }) }
    }

    @Test
    fun selectedIssueUsesTypedReferenceAndCancelLeavesTheCommandAlone() {
        mount()
        line.performClick().performTextInput("/issue")
        ui.onNodeWithText("Link an issue").performClick()
        ui.onNodeWithText("Cancel").performClick()
        line.assertTextEquals("/issue")
        ui.runOnIdle { assertTrue(commits.none { it is EditorAction.Structure }) }
        line.performClick().performTextInput(" ")
        ui.onNodeWithText("Link an issue").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Review").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Review").performClick()
        ui.runOnIdle {
            val action = commits.filterIsInstance<EditorAction.Structure>().single()
            assertEquals("i1", JSONObject(action.command).getString("id"))
            assertEquals("a", action.target)
            assertEquals("/issue ", action.clear?.before)
            assertTrue(requests.all { it.type == Resource.Issue.type })
        }
    }

    @Test
    fun aReadOnlyTransitionClosesAnOpenPicker() {
        mount()
        line.performClick().performTextInput("/issue")
        ui.onNodeWithText("Link an issue").performClick()
        ui.runOnIdle { frame.value = frame.value.copy(writable = false) }
        ui.onNodeWithText("Cancel").assertDoesNotExist()
        ui.onNodeWithText("Add block").assertDoesNotExist()
        ui.onNodeWithText("Read only").assertExists()
        ui.runOnIdle { assertTrue(commits.none { it is EditorAction.Structure }) }
    }
}
