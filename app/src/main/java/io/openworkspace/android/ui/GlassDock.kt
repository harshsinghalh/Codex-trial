package io.openworkspace.android.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import io.openworkspace.android.*
import io.openworkspace.android.data.Area
import kotlin.math.abs

internal val DockSpace = compositionLocalOf { 0.dp }

@Composable internal fun DockHost(
    visible: Boolean, tabs: List<Area>, selected: Area, go: (Area) -> Unit, content: @Composable () -> Unit
) {
    val style = LocalLook.current
    // The display list stays in the window. Only draw the underlying sibling, never the bar itself.
    val glass = visible && Build.VERSION.SDK_INT >= 31 && style.blur > 0
    val layer = if (glass) rememberGraphicsLayer() else null
    val capture = if (layer == null) Modifier else Modifier.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }
    CompositionLocalProvider(DockSpace provides if (visible) (style.height.heightDp + 20).dp else 0.dp) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().then(capture)) { content() }
            if (visible) GlassDock(tabs, selected, go, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), layer)
        }
    }
}

@Composable private fun GlassDock(
    tabs: List<Area>, selected: Area, go: (Area) -> Unit, modifier: Modifier, layer: GraphicsLayer?
) {
    val style = LocalLook.current
    val dark = style.sky != Sky.Light
    val liquid = style.dock == Dock.Liquid
    val solid = style.dock == Dock.Solid
    val accent = style.color
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val view = LocalView.current
    val ink = MaterialTheme.colorScheme.onSurface
    val fill = if (solid) MaterialTheme.colorScheme.surface else if (dark) Color(0xff1b2036) else Color(0xffedf5ff)
    val track = if (style.contrast) ink else Color.White.copy(if (dark) .35f else .91f)
    val active = tabs.indexOf(selected).let { if (it < 0) tabs.lastIndex else it }
    var hover by remember(tabs) { mutableIntStateOf(-1) }
    val index = if (hover >= 0) hover else active
    val dest = if (rtl) tabs.lastIndex - index else index
    val animation: AnimationSpec<Float> = when (style.motion) {
        Motion.Calm -> snap()
        Motion.Normal -> spring(dampingRatio = .94f, stiffness = 550f)
        Motion.Bouncy -> spring(dampingRatio = .68f, stiffness = 480f)
        Motion.Jelly -> spring(dampingRatio = .54f, stiffness = 335f)
    }
    val at = animateFloatAsState(dest.toFloat(), animation, label = "Selected workspace tab")
    val latest by rememberUpdatedState(go)
    val haptic by rememberUpdatedState(style.haptic)
    fun tick() {
        if (haptic) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
    val drag = if (!style.drag) Modifier else Modifier.pointerInput(tabs, rtl) {
        detectHorizontalDragGestures(
            onDragCancel = { hover = -1 },
            onDragEnd = {
                val release = tabs.getOrNull(hover)
                hover = -1
                if (release != null) latest(release)
            }
        ) { event, _ ->
            val next = tabAt(event.position.x, size.width.toFloat(), tabs.size, rtl)
            if (next != null && next != hover) {
                hover = next
                tick()
            }
        }
    }
    val outline = RoundedCornerShape(if (liquid) 50 else 33)
    BoxWithConstraints(modifier.widthIn(max = 560.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val gutter = minOf(style.inset.dp, ((maxWidth - 48.dp * tabs.size - 12.dp) / 2).coerceAtLeast(0.dp))
        val step = (maxWidth - gutter * 2 - 12.dp) / tabs.size
        val labels = style.labels && density.fontScale <= 1.22f && step >= 53.dp
        val cell = with(density) { step.toPx() }
        val edge = if (solid) 0.dp else if (style.glow) 10.dp else 3.dp
        Box(
            Modifier.padding(horizontal = gutter).fillMaxWidth().height(style.height.heightDp.dp)
                .shadow(edge, outline, ambientColor = Color(0xff493c89), spotColor = Color(0xff17265c))
                .clip(outline).border(1.dp, track, outline)
        ) {
            if (layer != null) {
                val radius = with(density) { style.blur.dp.toPx() }
                val effect = remember(radius) { BlurEffect(radius, radius, TileMode.Clamp) }
                Spacer(Modifier.matchParentSize().graphicsLayer { renderEffect = effect }.drawBehind {
                    val dx = (size.width - layer.size.width) / 2f
                    val dy = size.height + 10.dp.toPx() - layer.size.height
                    val zoom = 1f + style.lens * .006f
                    scale(zoom, zoom, Offset((at.value + .5f) * cell + 6.dp.toPx(), size.height / 2)) {
                        translate(dx, dy) { drawLayer(layer) }
                    }
                })
            }
            val opacity = if (solid) 1f else if (layer == null) .94f else .79f
            Spacer(Modifier.matchParentSize().background(Brush.verticalGradient(
                listOf(fill.copy(opacity), fill.copy(if (solid) 1f else opacity - .09f), fill.copy(opacity))
            )))
            if (liquid && style.glow) {
                Spacer(Modifier.matchParentSize().background(Brush.linearGradient(listOf(
                    accent.copy(.13f), Color.Transparent, Color(0xff95bafa).copy(.17f)
                ))))
            }
            Box(Modifier.padding(6.dp).fillMaxSize()) {
                val shape = RoundedCornerShape(if (liquid) 50 else 35)
                val light = if (style.glow && liquid) lerp(accent, accent.readable, .05f) else accent
                Box(Modifier.width(step).fillMaxHeight().graphicsLayer {
                    translationX = (if (rtl) at.value - tabs.lastIndex else at.value) * cell
                    val strain = if (liquid) abs(at.value - dest).coerceAtMost(1f) else 0f
                    scaleX = 1f + strain * .09f
                    scaleY = 1f - strain * .055f
                }.clip(shape).background(Brush.verticalGradient(listOf(light,accent,light)))
                    .border(1.dp, if (solid) ink.copy(.44f) else Color.White.copy(.65f), shape))
                Row(Modifier.matchParentSize().selectableGroup().then(drag)) {
                    tabs.forEachIndexed { i, area ->
                        val picked = i == index
                        val name = when (area) {
                            Area.Inbox -> "Inbox"
                            Area.Search -> "Search"
                            else -> area.title
                        }
                        Column(
                            Modifier.weight(1f).fillMaxHeight().clip(shape)
                                .selectable(i == active, role = Role.Tab, onClick = { tick(); latest(area) })
                                .semantics(mergeDescendants = true) { contentDescription = area.title },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            val color = if (picked) accent.readable else ink
                            Glyph(area.name, Modifier.size(if (labels) 21.dp else 25.dp), color)
                            if (labels) Text(name, Modifier.clearAndSetSemantics {}, color,
                                fontSize = 10.sp, lineHeight = 13.sp, fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (picked && style.contrast) Spacer(Modifier.width(12.dp).height(2.dp).background(color))
                        }
                    }
                }
            }
        }
    }
}
