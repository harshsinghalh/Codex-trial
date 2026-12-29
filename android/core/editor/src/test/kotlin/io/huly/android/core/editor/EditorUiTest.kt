// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.EditorAction
import io.huly.android.core.enginebridge.EditorFrame
import io.huly.android.core.enginebridge.Selection
import io.huly.android.core.enginebridge.markup
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EditorUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = mutableListOf<EditorAction>()

    private fun open(text: String) {
        val tree =
            markup(
                """
                {"type":"doc","content":[{"key":"p","type":"paragraph","content":[
                   {"key":"line","type":"text","text":"$text"}]}]}
                """.trimIndent(),
            )
        compose.setContent {
            HulyTheme {
                DocumentEditor(
                    "Research",
                    EditorFrame("doc", tree),
                    { actions.add(it) },
                    { error("Unexpected entity") },
                    { _, _ -> error("Unexpected image") },
                    header = {},
                )
            }
        }
    }

    @Test
    fun selectionAppliesBoldToOnlySelectedUtf16Range() {
        open("a🎨b")
        compose.onNodeWithTag("block-line").performClick().performTextInputSelection(TextRange(1, 3))
        compose.onNodeWithText("Bold").performClick()
        compose.runOnIdle {
            assertEquals(
                EditorAction.Mark(Selection("line", 1, 3), "bold", true),
                actions.filterIsInstance<EditorAction.Mark>().single(),
            )
        }
    }

    @Test
    fun headingCommandClearsInputAndInsertsAtNextPosition() {
        open("")
        compose.onNodeWithTag("block-line").performClick().performTextInput("/hd2")
        compose.onNodeWithText("Heading 2").performClick()
        compose.runOnIdle {
            val request = JSONObject(actions.filterIsInstance<EditorAction.Structure>().single().command)
            assertEquals(1, request.getInt("index"))
            assertEquals("heading", request.getString("type"))
            assertEquals(2, request.getInt("level"))
            val clear = actions.filterIsInstance<EditorAction.Structure>().single().clear
            assertEquals(EditorAction.Replace("line", "/hd2", ""), clear)
            assertEquals(listOf("/hd2"), actions.filterIsInstance<EditorAction.Replace>().map { it.after })
        }
    }
}
