// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.command

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Use the larger side of a separating fold. Prefer the reading edge for a tie. */
@Composable
internal fun PalettePanel(
    hinge: Rect?,
    dismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.matchParentSize().pointerInput(dismiss) { detectTapGestures { dismiss() } })
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val pane = density.usablePane(hinge, width, height, rtl)
        val keyboard = WindowInsets.ime.getBottom(density)
        val tall = (height - keyboard) / density.density >= 600f
        val inset = if (tall && hinge?.let { it.width > it.height } != true) 64.dp else 12.dp
        Surface(
            modifier =
                pane
                    .safeDrawingPadding()
                    .padding(start = 12.dp, end = 12.dp, top = inset, bottom = 12.dp)
                    .sizeIn(maxWidth = 560.dp, maxHeight = 640.dp)
                    .fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            content = content,
        )
    }
}

private fun Density.usablePane(
    hinge: Rect?,
    width: Float,
    height: Float,
    rtl: Boolean,
): Modifier =
    when {
        hinge == null -> Modifier
        hinge.height > hinge.width && hinge.left > 0 && hinge.right < width -> {
            val remaining = width - hinge.right
            if (hinge.left > remaining || (hinge.left == remaining && !rtl)) {
                Modifier.absolutePadding(right = (width - hinge.left).toDp())
            } else {
                Modifier.absolutePadding(left = hinge.right.toDp())
            }
        }
        hinge.width > hinge.height && hinge.top > 0 && hinge.bottom < height -> {
            if (hinge.top >= height - hinge.bottom) {
                Modifier.absolutePadding(bottom = (height - hinge.top).toDp())
            } else {
                Modifier.absolutePadding(top = hinge.bottom.toDp())
            }
        }
        else -> Modifier
    }
