// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.Theme
import io.huly.android.core.enginebridge.Space
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-port-mdpi")
class AccessUiTest {
    @get:Rule val ui = createComposeRule()
    private val screen = mutableStateOf(saved)
    private val actions = RecordingActions()

    private fun show(state: Access) {
        screen.value = state
        ui.setContent {
            HulyTheme(Theme.Oled) {
                Surface(Modifier.fillMaxSize(), color = LocalHulyColors.current.canvas) {
                    SignInContent(screen.value, actions, null)
                }
            }
        }
    }

    @Test fun opensCachedWorkspaceBySlugDuringRefresh() {
        val many = (1..1000).map { Space("id$it", "path$it", "Office $it", "active") }.toPersistentList()
        show(picker.copy(spaces = many, refresh = WorkspaceRequest(team)))
        ui.onNodeWithText("Updating workspaces…").assertIsDisplayed()
        ui.onNodeWithText("Refresh").assertIsNotEnabled()
        ui.onNodeWithText("Office 1000").assertDoesNotExist()
        val find = ui.onNode(hasSetTextAction())
        find.performTextInput(" Office 998 ")
        ui.onNodeWithText("Office 998").assertIsDisplayed()
        find.performTextReplacement(" PATH1000 ")
        ui.onNodeWithText("Office 1000").assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(listOf("open a id1000"), actions.events) }
    }

    @Test fun emptyResultsClearAndNewProfileDoesNotInheritQuery() {
        show(picker)
        ui.onNode(hasSetTextAction()).performTextInput("missing")
        ui.onNodeWithText("No matching workspaces").assertIsDisplayed()
        ui.onNodeWithText("Clear").performClick()
        ui.onNodeWithText("Design studio").assertIsDisplayed()
        ui.onNode(hasSetTextAction()).performTextInput("design")
        ui.runOnIdle { screen.value = picker.copy(profile = studio) }
        ui.onNodeWithText("Mobile team").assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(listOf("open b two"), actions.events) }
    }

    @Test fun retryAndCreateAreExclusiveWithForegroundWork() {
        show(picker.copy(busy = true))
        ui.onNodeWithText("Design studio").assertIsNotEnabled()
        ui.onNodeWithText("New workspace").assertIsNotEnabled()
        ui.onNodeWithText("Sign out").assertIsNotEnabled()
        ui.runOnIdle { screen.value = picker.copy(spaces = persistentListOf(), message = "Offline") }
        ui.onNodeWithText("No saved workspaces.", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Refresh").performClick()
        ui.onNodeWithText("New workspace").performClick()
        val field = ui.onNode(hasSetTextAction())
        field.performTextInput("   ")
        ui.onNodeWithText("Create workspace").assertIsNotEnabled()
        field.performTextReplacement("  Finance  ")
        ui.onNodeWithText("Create workspace").performClick()
        ui.runOnIdle { assertEquals(listOf("use a", "create Finance"), actions.events) }
    }

    @Test fun signOutRequiresExplicitConfirmationForThisServer() {
        show(picker)
        ui.onNodeWithText("Sign out").performClick()
        val dialog = hasAnyAncestor(isDialog())
        ui.onNode(dialog and hasText(team.front, substring = true)).assertIsDisplayed()
        ui.onNodeWithText("Sign out of ${team.label}?").assertIsDisplayed()
        ui.onNodeWithText("Cancel").performClick()
        ui.runOnIdle { assertTrue(actions.events.isEmpty()) }
        ui.onNodeWithText("Sign out").performClick()
        ui.onNode(dialog and hasText("Sign out")).performClick()
        ui.runOnIdle { assertEquals(listOf("forget a"), actions.events) }
    }

    @Test fun anotherServerCannotReceiveThePreviousCredentials() {
        show(saved.copy(site = server))
        ui.onAllNodes(hasSetTextAction())[0].performTextInput(team.label)
        ui.onAllNodes(hasSetTextAction())[1].performTextInput("local test")
        ui.onNodeWithText("Sign in").assertIsEnabled()
        ui.runOnIdle { screen.value = saved.copy(site = server.copy(front = studio.front, accounts = studio.accounts)) }
        ui.onNodeWithText("Sign in").assertIsNotEnabled()
        ui.onNodeWithText(team.label).assertDoesNotExist()
        ui.onAllNodes(hasSetTextAction())[0].performTextInput(studio.label)
        ui.onNodeWithText("Sign in").assertIsNotEnabled()
        ui.runOnIdle { assertTrue(actions.events.isEmpty()) }
    }

    @Test fun freshCodeForSameAddressRestoresVerificationWithEmptySecret() {
        val login = saved.copy(site = server, otpFor = team.label, codeRequest = 1)
        show(login)
        ui.onNode(hasSetTextAction() and hasText("One-time code")).performTextInput("12345")
        ui.onNodeWithText("Verify code").assertIsEnabled()
        ui.onNodeWithText("Email me a code").performScrollTo().performClick()
        ui.onNodeWithText("Email me a code").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(listOf("RequestCode ${team.label}"), actions.events)
            screen.value = login.copy(codeRequest = 2)
        }
        ui.onNodeWithText("Verify code").assertIsNotEnabled()
        ui.onNodeWithText(team.label).assertIsNotEnabled()
    }

    @Test fun unsupportedServerAllowsCertificateInspectionOnly() {
        show(saved.copy(site = server.copy(version = "0.8.0")))
        ui.onNodeWithText("This client supports", substring = true).assertIsDisplayed()
        ui.onNodeWithText("View TLS certificate").performClick()
        ui.onNodeWithText(server.certificate).assertIsDisplayed()
        ui.onNodeWithText("Hide certificate").performClick()
        ui.onNodeWithText(server.certificate).assertDoesNotExist()
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.onNodeWithText("Use OAuth with PKCE").assertDoesNotExist()
        ui.onNodeWithText("Accounts and servers").performClick()
        ui.runOnIdle { assertEquals(listOf("accounts"), actions.events) }
    }
}
