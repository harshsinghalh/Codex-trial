// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.command

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

private val openDistance = 32.dp

/** Only the phone tab strip owns this gesture. Leave horizontal scrolling and taps to the tabs. */
@Composable
fun Modifier.paletteSwipe(open: () -> Unit): Modifier {
    val currentOpen by rememberUpdatedState(open)
    return pointerInput(Unit) {
        val threshold = openDistance.toPx()
        var distance = 0f
        detectVerticalDragGestures(
            onDragStart = { distance = 0f },
            onDragEnd = { if (distance >= threshold) currentOpen() },
            onVerticalDrag = { _, delta -> distance -= delta },
        )
    }
}
