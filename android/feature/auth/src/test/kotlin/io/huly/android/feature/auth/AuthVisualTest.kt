// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.Theme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private const val PHONE = "w360dp-h800dp-port-mdpi"

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class AuthVisualTest {
    @get:Rule val ui = createComposeRule()

    @Test fun oledPhone() = capture("oled", Theme.Oled)

    @Test fun lightPhone() = capture("light", Theme.Light)

    @Test fun accessiblePhone() = capture("large", Theme.Oled, scale = 2f)

    @Test
    @Config(qualifiers = "ar-ldrtl-$PHONE")
    fun arabicPhone() = capture("rtl", Theme.Light, rtl = true)

    @Test
    @Config(qualifiers = "w840dp-h840dp-port-mdpi")
    fun unfolded() = capture("fold", Theme.Dark, hinge = Rect(412f, 0f, 428f, 840f))

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun expanded() = capture("expanded", Theme.Dark)

    private fun capture(
        name: String,
        theme: Theme,
        scale: Float = 1f,
        rtl: Boolean = false,
        hinge: Rect? = null,
    ) {
        val actions = RecordingActions()
        val anonymous = Access(busy = false)
        val login = saved.copy(site = server)
        val screen = mutableStateOf(anonymous)
        val examples =
            listOf(
                "server" to anonymous,
                "profiles" to saved,
                "login" to login,
                "otp" to login.copy(otpFor = team.label, codeRequest = 1L),
                "workspaces" to picker,
            )
        ui.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, scale),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                HulyTheme(theme) {
                    Surface(modifier = Modifier.fillMaxSize(), color = LocalHulyColors.current.canvas) {
                        SignInContent(screen.value, actions, hinge)
                    }
                }
            }
        }
        for ((page, state) in examples) {
            ui.runOnIdle { screen.value = state }
            ui.waitForIdle()
            if (rtl && state.site != null) {
                ui.onNodeWithText("البريد الإلكتروني").assertExists()
                ui.onNodeWithText("Email address").assertDoesNotExist()
            }
            if (hinge != null) {
                val bounds = ui.onAllNodes(hasSetTextAction())[0].fetchSemanticsNode().boundsInRoot
                assertTrue(bounds.left >= hinge.right)
            }
            val controls = ui.onAllNodes(hasClickAction())
            val count = controls.fetchSemanticsNodes().size
            assertTrue(count > 0)
            for (index in 0 until count) {
                controls[index].assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            }
            val golden = File("src/test/screenshots/$name-$page.png")
            ui.onRoot().captureRoboImage(golden, RoborazziOptions(taskType = RoborazziTaskType.Verify))
        }
        assertTrue(actions.events.isEmpty())
    }
}
