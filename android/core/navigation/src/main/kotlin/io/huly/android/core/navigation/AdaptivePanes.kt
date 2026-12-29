// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.navigation

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.LocalReducedMotion
import kotlinx.coroutines.CancellationException

@Composable
private fun Handle(
    width: Float,
    adjustable: Boolean,
    change: (Float) -> Unit,
) {
    val density = LocalDensity.current.density
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val adjustment = rememberDraggableState { change(it / density) }
    val modifier =
        if (adjustable) {
            Modifier
                .semantics { contentDescription = "Resize pane" }
                .draggable(adjustment, Orientation.Horizontal, reverseDirection = rtl)
        } else {
            Modifier
        }
    Spacer(modifier.width(width.dp).fillMaxHeight().background(LocalHulyColors.current.borderHairline))
}

@Composable
fun AdaptivePanes(
    selected: Boolean,
    onBack: () -> Unit,
    navigation: @Composable (Width) -> Unit,
    list: @Composable () -> Unit,
    detail: @Composable () -> Unit,
    inspector: @Composable () -> Unit,
) {
    val posture = currentWindowAdaptiveInfo().windowPosture
    val density = LocalDensity.current.density
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val hinge = posture.hingeList.firstOrNull { it.isSeparating || it.isOccluding }
    var listDelta by rememberSaveable { mutableFloatStateOf(0f) }
    var sideDelta by rememberSaveable { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full = maxWidth.value
        val form = widthFor(full.toInt())
        val fold =
            hinge?.takeIf { it.isVertical }?.bounds?.let {
                if (rtl) {
                    Fold(full - it.right / density, full - it.left / density)
                } else {
                    Fold(it.left / density, it.right / density)
                }
            }
        val panes = divide(full, fold, listDelta, sideDelta)
        when {
            posture.isTabletop && hinge != null ->
                Column {
                    Box(Modifier.height((hinge.bounds.top / density).dp)) { detail() }
                    Spacer(Modifier.height((hinge.bounds.height / density).dp))
                    Box(Modifier.weight(1f)) { list() }
                    navigation(Width.Phone)
                }
            panes.list == 0f -> PhonePane(selected, onBack, navigation, list, detail)
            else ->
                Row(Modifier.fillMaxSize()) {
                    if (form != Width.Phone) Box(Modifier.width(form.rail.dp)) { navigation(form) }
                    Box(Modifier.width(panes.list.dp)) { list() }
                    Handle(panes.gutter, panes.adjustable) { listDelta = panes.list + it - form.initialList }
                    Box(Modifier.weight(1f)) { detail() }
                    if (panes.inspector > 0f) {
                        Handle(panes.gutter, panes.adjustable) { sideDelta = panes.inspector - it - 320f }
                        Box(Modifier.width(panes.inspector.dp)) { inspector() }
                    }
                }
        }
    }
}

@Composable
private fun PhonePane(
    selected: Boolean,
    onBack: () -> Unit,
    navigation: @Composable (Width) -> Unit,
    list: @Composable () -> Unit,
    detail: @Composable () -> Unit,
) {
    var progress by rememberSaveable { mutableFloatStateOf(0f) }
    val reduced = LocalReducedMotion.current
    PredictiveBackHandler(selected) { events ->
        try {
            events.collect { progress = it.progress }
            onBack()
        } catch (_: CancellationException) {
            progress = 0f
        } finally {
            progress = 0f
        }
    }
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier.weight(1f).graphicsLayer {
                val p = progress
                scaleX = if (reduced) 1f else 1f - 0.08f * p
                scaleY = scaleX
                alpha = if (reduced) 1f - p else 1f
                shape = RoundedCornerShape((24f * p).dp)
                clip = p > 0f
            },
        ) {
            if (selected) detail() else list()
        }
        if (!selected) navigation(Width.Phone)
    }
}
