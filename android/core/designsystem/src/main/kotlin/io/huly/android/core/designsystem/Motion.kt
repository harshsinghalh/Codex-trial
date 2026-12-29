// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.designsystem

import android.os.Build
import android.view.View
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import android.view.HapticFeedbackConstants as H

object HulyMotion {
    private const val FAST = 1400f
    private const val FLUID = 520f
    private const val SMOOTH = 0.92f
    private const val SPATIAL = 380f
    private const val TRAVEL = 0.88f
    private const val LIFT = 600f
    private const val BOUNCE = 0.78f
    private const val FADE = 110

    fun <T> snap(): SpringSpec<T> = spring(Spring.DampingRatioNoBouncy, FAST)

    fun <T> fluid(): SpringSpec<T> = spring(SMOOTH, FLUID)

    fun <T> spatial(): SpringSpec<T> = spring(TRAVEL, SPATIAL)

    fun <T> tactileLift(): SpringSpec<T> = spring(BOUNCE, LIFT)

    val spatialIntOffset = spring(TRAVEL, SPATIAL, IntOffset(1, 1))

    fun <T> quickFade(durationMs: Int = FADE) = tween<T>(durationMs)
}

enum class Tactile { Pickup, Slot, Drop, Armed, Confirm, Reject }

fun View.feedback(kind: Tactile) {
    val android11 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    val android14 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    val effect =
        when (kind) {
            Tactile.Pickup -> if (android14) H.DRAG_START else H.LONG_PRESS
            Tactile.Slot -> if (android14) H.SEGMENT_FREQUENT_TICK else H.CLOCK_TICK
            Tactile.Drop -> if (android11) H.GESTURE_END else H.CLOCK_TICK
            Tactile.Armed -> if (android14) H.GESTURE_THRESHOLD_ACTIVATE else H.TEXT_HANDLE_MOVE
            Tactile.Confirm -> if (android11) H.CONFIRM else H.CLOCK_TICK
            Tactile.Reject -> if (android11) H.REJECT else H.LONG_PRESS
        }
    performHapticFeedback(effect)
}

@Composable
fun Modifier.hulyFocusRing(): Modifier {
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = LocalHulyColors.current
    val ring = if (keyboard && focused) Modifier.border(2.dp, colors.accentPrimary) else Modifier
    return onFocusChanged { focused = it.isFocused }
        .hoverable(interaction)
        .drawWithContent {
            drawContent()
            if (hovered) drawRect(colors.textPrimary.copy(alpha = 0.04f))
        }.then(ring)
}
