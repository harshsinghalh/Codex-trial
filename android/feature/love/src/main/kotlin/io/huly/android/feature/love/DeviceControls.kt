// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun DeviceControls(
    call: Meeting,
    media: MediaControls,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(
            onClick = media::microphone,
            enabled = !media.busy && !call.audio.muted,
        ) {
            Text(
                when {
                    call.audio.muted -> "System muted"
                    media.mic -> "Mute"
                    else -> "Unmute"
                },
            )
        }
        AudioRoute(call.audio)
        if (call.video) {
            TextButton(onClick = media::bandwidth, enabled = !media.busy) {
                Text(if (media.audioOnly) "Receive video" else "Audio only")
            }
            if (!media.audioOnly) {
                CameraButtons(call, media)
                ShareButton(call, media)
            }
        }
    }
}

@Composable
private fun AudioRoute(routes: SoundRoutes) {
    var expanded by remember { mutableStateOf(false) }
    if (routes.names.isNotEmpty()) {
        Box {
            TextButton(onClick = { expanded = true }) {
                Text("Output · " + (routes.names.getOrNull(routes.selected) ?: "Choose"))
            }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                routes.names.forEachIndexed { index, label ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            expanded = false
                            routes.select(index)
                        },
                    )
                }
            }
        }
    }
}

private fun Meeting.canCapture(controls: MediaControls) =
    OfficeCalls.current === this && media === controls && !controls.audioOnly

@Composable
private fun CameraButtons(
    call: Meeting,
    media: MediaControls,
) {
    val context = LocalContext.current
    val devices = context.packageManager
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted && call.canCapture(media)) {
                media.camera(true)
            } else {
                call.notice = "Camera remains off"
            }
        }
    if (devices.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
        TextButton(
            onClick = {
                if (media.camera || context.granted(Manifest.permission.CAMERA)) {
                    media.camera(!media.camera)
                } else {
                    permission.launch(Manifest.permission.CAMERA)
                }
            },
            enabled = !media.busy,
        ) { Text(if (media.camera) "Camera off" else "Camera on") }
        if (media.camera && devices.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT) &&
            devices.hasSystemFeature(PackageManager.FEATURE_CAMERA)
        ) {
            TextButton(onClick = media::flip, enabled = !media.busy) { Text("Flip") }
        }
    }
}

@Composable
private fun ShareButton(
    call: Meeting,
    media: MediaControls,
) {
    val context = LocalContext.current
    val projection = context.getSystemService(MediaProjectionManager::class.java) ?: return
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null && call.canCapture(media)) {
                media.share(data)
            } else {
                call.notice = "Screen sharing did not start"
            }
        }
    TextButton(
        onClick = {
            if (media.sharing) {
                media.share(null)
            } else {
                runCatching { picker.launch(projection.createScreenCaptureIntent()) }
                    .onFailure { call.notice = "Screen sharing is unavailable" }
            }
        },
        enabled = !media.busy,
    ) { Text(if (media.sharing) "Stop sharing" else "Share screen") }
}
