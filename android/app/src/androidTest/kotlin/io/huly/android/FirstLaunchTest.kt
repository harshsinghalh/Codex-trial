// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import android.os.Build
import android.view.WindowManager
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.accessibility.disableAccessibilityChecks
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.accessibility.AccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Run on a clean test device so the default privacy setting and onboarding are exercised. */
@RunWith(AndroidJUnit4::class)
class FirstLaunchTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Before fun checkAccessibility() {
        val validator = AccessibilityChecks.enable().setRunChecksFromRootView(true)
        if (Build.VERSION.SDK_INT >= 34) ui.enableAccessibilityChecks(validator)
    }

    @After fun finishChecks() {
        if (Build.VERSION.SDK_INT >= 34) ui.disableAccessibilityChecks()
        AccessibilityChecks.disable()
    }

    @Test fun secureLaunchAndInsecureAddressRecovery() {
        ui.onNodeWithText("Connect to your server").assertExists()
        ui.runOnIdle {
            val flags = ui.activity.window.attributes.flags
            assertTrue(flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        }
        val field = ui.onNode(hasSetTextAction())
        val submit = ui.onNodeWithText("Check server")
        submit.assertIsNotEnabled()
        val settings = ui.onNodeWithText("Certificate and service settings")
        settings.performScrollTo().performClick()
        ui.onNodeWithText("Service overrides in JSON").performScrollTo().assertIsEnabled()
        settings.performScrollTo().performClick()
        ui.onNodeWithText("Service overrides in JSON").assertDoesNotExist()
        field.performTextInput("http://insecure.invalid")
        submit.assertIsEnabled().performScrollTo().performClick()
        val alert = ui.onNodeWithText("Check the HTTPS address", substring = true)
        alert.assertExists()
        field.performTextClearance()
        alert.assertDoesNotExist()
        submit.assertIsNotEnabled()
        ui.onNodeWithText("Password").assertDoesNotExist()
    }
}
