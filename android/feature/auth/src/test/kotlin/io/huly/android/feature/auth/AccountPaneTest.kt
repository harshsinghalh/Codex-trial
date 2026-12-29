// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.designsystem.Theme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w840dp-h840dp-port-mdpi")
class AccountPaneTest {
    @get:Rule val ui = createComposeRule()

    private fun layout(
        fold: Rect,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ): Rect {
        val actions = RecordingActions()
        ui.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                HulyTheme(Theme.Dark) {
                    Box(Modifier.fillMaxSize().absolutePadding(left = 72.dp, top = 60.dp)) {
                        SignInContent(Access(busy = false), actions, fold)
                    }
                }
            }
        }
        ui.waitForIdle()
        return ui.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
    }

    @Test fun asymmetricRtlFoldAvoidsSystemBarAndHinge() {
        val hinge = Rect(400f, 0f, 436f, 840f)
        val address = layout(hinge, LayoutDirection.Rtl)
        assertTrue(address.left >= 72f && address.right <= hinge.left)
        assertTrue(
            ui
                .onNodeWithText("Huly")
                .fetchSemanticsNode()
                .boundsInRoot.left >= hinge.right,
        )
    }

    @Test fun narrowLeftPaneUsesLargerRightPane() {
        val hinge = Rect(180f, 0f, 200f, 840f)
        assertTrue(layout(hinge).left >= hinge.right)
    }

    @Test fun horizontalHingeKeepsActionsOnLargerTopPane() {
        val hinge = Rect(0f, 502f, 840f, 520f)
        val address = layout(hinge)
        assertTrue(address.top >= 60f && address.bottom <= hinge.top)
        assertTrue(
            ui
                .onNodeWithText("Check server")
                .fetchSemanticsNode()
                .boundsInRoot.bottom <= hinge.top,
        )
    }
}
