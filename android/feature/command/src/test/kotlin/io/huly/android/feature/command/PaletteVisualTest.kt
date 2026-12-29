// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.command

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.Theme
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.persistentListOf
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
class PaletteVisualTest {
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
        val query = if (rtl) "خطة" else "Launch"
        val first = if (rtl) "خطة الإطلاق" else "Launch checklist"
        val results =
            persistentListOf(
                Record("1", "tracker:class:Issue", first, "{}"),
                Record("2", "document:class:Document", if (rtl) "خطة الفريق" else "Launch notes", "{}"),
                Record("3", "chunter:class:Channel", if (rtl) "خطة العمل" else "Launch team", "{}"),
            )
        ui.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, scale),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                HulyTheme(theme) {
                    Box(Modifier.fillMaxSize().background(LocalHulyColors.current.canvas)) {
                        PalettePanel(hinge, {}) {
                            PaletteContent(true, { results }, { error("Unexpected remote lookup") }, {}) {}
                        }
                    }
                }
            }
        }
        val field = ui.onNode(hasSetTextAction())
        field.performTextInput(query)
        ui.waitForIdle()
        ui.onNodeWithText(first).assertIsDisplayed()
        if (hinge != null) assertTrue(field.fetchSemanticsNode().boundsInRoot.right <= hinge.left)
        val golden = File("src/test/screenshots/$name.png")
        ui.onRoot().captureRoboImage(golden, RoborazziOptions(taskType = RoborazziTaskType.Verify))
    }
}
