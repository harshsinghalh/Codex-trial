// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ServerFormTest {
    @get:Rule val ui = createComposeRule()

    @Test fun rejectsHttpBeforeDiscoveryAndRecoversOnCorrection() {
        val requests = mutableListOf<String>()
        ui.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ServerForm(false) { requests += it.front }
                }
            }
        }
        val field = ui.onNode(hasSetTextAction())
        val submit = ui.onNodeWithText("Check server")
        val error = ui.onNodeWithText("Check the HTTPS address", substring = true)
        submit.assertIsNotEnabled()
        field.performTextInput("http://insecure.invalid")
        submit.assertIsEnabled().performScrollTo().performClick()
        error.assertExists()
        ui.runOnIdle { assertTrue(requests.isEmpty()) }
        field.performTextClearance()
        error.assertDoesNotExist()
        submit.assertIsNotEnabled()
        field.performTextInput("https://team.invalid/path")
        submit.performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("https://team.invalid/path/"), requests) }
    }
}
