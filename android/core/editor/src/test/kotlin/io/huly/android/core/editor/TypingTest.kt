// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import io.huly.android.core.designsystem.HulyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TypingTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun replaceSelectionInMultilingualText() {
        val state = TextFieldState()
        compose.setContent {
            HulyTheme {
                TextInput(state, MaterialTheme.typography.bodyLarge, Modifier.testTag("line"))
            }
        }
        val line = compose.onNodeWithTag("line")
        line.performClick()
        line.performTextInput("Go 🎨 now")
        line.performTextInputSelection(TextRange(3, 5))
        compose.runOnIdle { assertEquals(TextRange(3, 5), state.selection) }
        line.performTextInput("नमस्ते")
        compose.runOnIdle { assertEquals("Go नमस्ते now", state.text.toString()) }
    }
}
