// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import io.huly.android.core.designsystem.HulyTheme
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReviewPhotoTest {
    @get:Rule val ui = createComposeRule()
    private val connected = mutableStateOf(true)
    private val visible = mutableStateOf(true)
    private val send get() = ui.onNodeWithText("Upload and insert")

    private fun mount(upload: PhotoUpload) {
        val photo = decodePhoto(samplePng())
        ui.setContent {
            HulyTheme {
                if (visible.value) ReviewPhoto(photo, connected.value, { visible.value = false }, upload)
            }
        }
    }

    @Test
    fun previewCanBeDismissedWithoutUpload() {
        mount { error("Unexpected transfer") }
        send.assertIsNotEnabled()
        ui.onNodeWithText("Cancel").performClick()
        send.assertDoesNotExist()
        assertFalse(visible.value)
    }

    @Test
    fun requiresConnectionAndKeepsLabelForRetry() {
        val calls = mutableListOf<String>()
        connected.value = false
        mount {
            calls.add(it)
            if (calls.size == 1) throw IOException()
        }
        ui.onNode(hasSetTextAction()).performTextInput("  Map  ")
        send.assertIsNotEnabled()
        ui.runOnIdle { connected.value = true }
        send.assertIsEnabled().performClick()
        ui.onNodeWithText("Upload failed. Check your connection and try again.").assertExists()
        send.performClick()
        ui.runOnIdle { assertEquals(listOf("Map", "Map"), calls) }
    }

    @Test
    fun preventsDuplicateRequestsAndCancelsOnDismiss() {
        var cancelled = false
        mount {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        ui.onNode(hasSetTextAction()).performTextInput("Trip")
        send.performClick()
        send.assertIsNotEnabled()
        ui.onNodeWithText("Cancel").performClick()
        ui.runOnIdle { assertTrue(cancelled) }
    }
}
