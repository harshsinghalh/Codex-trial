// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.command

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
class PaletteGestureTest {
    @get:Rule val ui = createComposeRule()
    private val bar get() = ui.onNodeWithTag("tabs")
    private val scroll = ScrollState(0)
    private var opened = 0
    private var taps = 0

    @Before fun mount() {
        ui.setContent {
            Box(
                Modifier
                    .size(320.dp, 64.dp)
                    .testTag("tabs")
                    .paletteSwipe { opened++ }
                    .horizontalScroll(scroll),
            ) {
                Box(Modifier.size(720.dp, 64.dp).clickable { taps++ })
            }
        }
    }

    @Test fun upwardDragOpensOnceWithoutSelectingATab() {
        bar.performTouchInput { swipeUp(startY = bottom, endY = -height.toFloat()) }
        ui.runOnIdle {
            assertEquals(1, opened)
            assertEquals(0, taps)
        }
    }

    @Test fun horizontalScrollAndTapsStillWork() {
        bar.performTouchInput { click() }
        bar.performTouchInput { swipeLeft() }
        ui.runOnIdle {
            assertTrue(scroll.value > 0)
            assertEquals(1, taps)
            assertEquals(0, opened)
        }
    }

    @Test fun shortDownwardAndCancelledDragsDoNotOpen() {
        bar.performTouchInput { swipeDown() }
        bar.performTouchInput { swipe(center, center - Offset(0f, height / 3f)) }
        bar.performTouchInput {
            down(center)
            moveBy(Offset(0f, -height.toFloat()))
            cancel()
        }
        ui.runOnIdle { assertEquals(0, opened) }
    }
}
