// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Space
import io.livekit.android.renderer.TextureViewRenderer
import kotlin.math.roundToInt

@Composable
fun CallOverlay(
    profile: Profile,
    space: Space,
    desk: OfficeDesk,
) {
    val host = LocalActivity.current as? ComponentActivity ?: return
    var pip by remember(host) { mutableStateOf(host.isInPictureInPictureMode) }
    DisposableEffect(host) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { pip = it.isInPictureInPictureMode }
        host.addOnPictureInPictureModeChangedListener(listener)
        onDispose { host.removeOnPictureInPictureModeChangedListener(listener) }
    }
    if (!pip) desk.RequestDialogs()
    val meeting = OfficeCalls.current
    if (meeting == null || profile.id != meeting.profile.id || space.id != meeting.space.id) {
        if (pip) Box(Modifier.fillMaxSize().background(Color.Black))
        LaunchedEffect(meeting, pip) {
            meeting?.hangUp()
            if (pip) host.moveTaskToBack(true)
        }
        return
    }
    key(meeting.id) {
        var small by remember { mutableStateOf(false) }
        BackHandler(enabled = !pip && !small) { small = true }
        when {
            pip -> Featured(meeting)
            small -> FloatingCall(meeting) { small = false }
            else -> CallPanel(meeting, desk) { small = true }
        }
    }
}

@Composable
private fun FloatingCall(
    call: Meeting,
    expand: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = minOf(176.dp, maxWidth)
        val height = minOf(112.dp, maxHeight)
        val end = with(LocalDensity.current) { (maxWidth - width).toPx() }
        val bottom = with(LocalDensity.current) { (maxHeight - height).toPx() }
        var point by remember(end, bottom) { mutableStateOf(Offset(end, bottom / 2)) }
        Surface(
            onClick = expand,
            modifier =
                Modifier
                    .absoluteOffset { IntOffset(point.x.roundToInt(), point.y.roundToInt()) }
                    .size(width, height)
                    .semantics { contentDescription = "Expand ongoing call" }
                    .pointerInput(end, bottom) {
                        detectDragGestures { change, delta ->
                            change.consume()
                            point =
                                Offset((point.x + delta.x).coerceIn(0f, end), (point.y + delta.y).coerceIn(0f, bottom))
                        }
                    },
            shape = MaterialTheme.shapes.large,
            shadowElevation = 8.dp,
        ) { Featured(call) }
    }
}

@Composable
private fun Featured(call: Meeting) {
    val media = call.media
    val tile = media?.tiles?.firstOrNull { !it.local && (it.sharing || it.speaking) } ?: media?.tiles?.firstOrNull()
    if (media != null && tile != null) {
        ParticipantTile(media, tile)
    } else {
        Surface(Modifier.fillMaxSize()) { Text(call.status, Modifier.padding(12.dp)) }
    }
}

@Composable
private fun CallPanel(
    call: Meeting,
    desk: OfficeDesk,
    minimize: () -> Unit,
) {
    val posture = currentWindowAdaptiveInfo().windowPosture
    val hinge = posture.hingeList.firstOrNull { !it.isVertical && it.isSeparating }?.bounds
    Surface(Modifier.fillMaxSize()) {
        BoxWithConstraints {
            val height = maxHeight
            Column {
                if (posture.isTabletop && hinge != null) {
                    Box(Modifier.height(with(LocalDensity.current) { hinge.top.toDp() })) { Participants(call) }
                    Spacer(Modifier.height(with(LocalDensity.current) { hinge.height.toDp() }))
                } else {
                    Box(Modifier.weight(1f)) { Participants(call) }
                }
                Column(Modifier.heightIn(max = height * 0.55f).verticalScroll(rememberScrollState()).padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = minimize) { Text("Minimize") }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = call::hangUp,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        ) { Text("Leave") }
                    }
                    Text(call.source.title + " · " + call.status, style = MaterialTheme.typography.titleMedium)
                    call.notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    call.media?.let { media ->
                        desk.InviteButton()
                        DeviceControls(call, media)
                        if (!media.audioOnly) PictureButton(call)
                    }
                }
            }
        }
    }
}

@Composable
private fun PictureButton(call: Meeting) {
    val activity = LocalActivity.current ?: return
    if (activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
        TextButton(onClick = {
            val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
            if (!runCatching { activity.enterPictureInPictureMode(params) }.getOrDefault(false)) {
                call.notice = "Picture-in-picture is unavailable"
            }
        }) { Text("Picture-in-picture") }
    }
}

@Composable
private fun Participants(call: Meeting) {
    val media = call.media
    if (media == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(call.status) }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(168.dp),
            modifier = Modifier.fillMaxSize().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(media.tiles, key = { it.key }, span = {
                androidx.compose.foundation.lazy.grid
                    .GridItemSpan(if (it.sharing) maxLineSpan else 1)
            }) { tile ->
                Surface(Modifier.aspectRatio(1.5f), shape = MaterialTheme.shapes.medium) {
                    ParticipantTile(media, tile)
                }
            }
        }
    }
}

@Composable
private fun ParticipantTile(
    media: MediaControls,
    tile: Tile,
) {
    val track = media.videoFor(tile.key)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        if (track != null) {
            key(track) {
                AndroidView(
                    factory = { context ->
                        TextureViewRenderer(context).also {
                            media.init(it)
                            track.addRenderer(it)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    onRelease = {
                        track.removeRenderer(it)
                        it.release()
                    },
                    update = { it.setMirror(false) },
                )
            }
        }
        val mic =
            if (tile.muted) {
                " · Muted"
            } else if (tile.speaking) {
                " · Speaking"
            } else {
                ""
            }
        val share = if (tile.sharing) " · Screen" else ""
        Text(
            tile.name + share + mic,
            Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = 0.8f)).padding(6.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
