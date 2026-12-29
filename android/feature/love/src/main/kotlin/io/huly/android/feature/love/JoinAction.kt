// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

internal fun Context.granted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

internal fun joinPermissions(api: Int) =
    buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (api >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_CONNECT)
        if (api >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }

@Composable
internal fun withMicrophone(connected: Boolean): ((() -> Unit) -> Unit)? {
    val context = LocalContext.current
    var pending by remember(connected) { mutableStateOf<(() -> Unit)?>(null) }
    val permissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            val selected = pending
            pending = null
            if (selected != null && connected && OfficeCalls.current == null) {
                if (context.granted(Manifest.permission.RECORD_AUDIO)) {
                    selected()
                } else {
                    Toast.makeText(context, "Microphone permission is needed for calls.", Toast.LENGTH_LONG).show()
                }
            }
        }
    if (OfficeCalls.current != null || !connected || pending != null) return null
    return { action ->
        val required = joinPermissions(Build.VERSION.SDK_INT).filterNot(context::granted)
        if (required.isEmpty()) {
            action()
        } else {
            pending = action
            permissions.launch(required.toTypedArray())
        }
    }
}
