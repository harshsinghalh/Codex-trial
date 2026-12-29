// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.telecom.DisconnectCause
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlResult
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallsManager
import com.twilio.audioswitch.AudioDeviceChangeListener
import io.livekit.android.audio.AudioSwitchHandler
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val DISCONNECT_TIMEOUT = 4000L

@Stable
internal class SoundRoutes {
    var names by mutableStateOf(persistentListOf<String>())
        private set
    var selected by mutableStateOf(-1)
        private set
    var muted by mutableStateOf(false)
        private set
    private var choose: (Int) -> Unit = {}

    fun select(index: Int) {
        if (index in names.indices) choose(index)
    }

    suspend fun telecom(
        scope: CallControlScope,
        mutedBySystem: suspend () -> Unit,
        declined: () -> Unit,
        call: suspend () -> Unit,
    ) = coroutineScope {
        check(scope.setActive() is CallControlResult.Success)
        launch {
            scope.isMuted.collect {
                muted = it
                if (it) mutedBySystem()
            }
        }
        launch {
            kotlinx.coroutines.flow
                .combine(scope.availableEndpoints, scope.currentCallEndpoint) { list, active ->
                    names = list.map { it.name.toString() }.toPersistentList()
                    selected = list.indexOfFirst { it.identifier == active.identifier }
                    choose = { i ->
                        launch {
                            if (scope.requestEndpointChange(list[i]) is CallControlResult.Error) declined()
                        }
                    }
                }.collect {}
        }
        call()
    }

    suspend fun fallback(
        switch: AudioSwitchHandler,
        interrupted: () -> Unit,
        call: suspend () -> Unit,
    ) = coroutineScope {
        val changed: AudioDeviceChangeListener =
            { list, active ->
                launch {
                    names = list.map { it.name }.toPersistentList()
                    selected = list.indexOf(active)
                    choose = { i -> switch.selectDevice(list[i]) }
                }
            }
        val focus =
            AudioManager.OnAudioFocusChangeListener {
                if (it < 0) launch { interrupted() }
            }
        switch.registerAudioDeviceChangeListener(changed)
        switch.registerOnAudioFocusChangeListener(focus)
        try {
            call()
        } finally {
            switch.unregisterOnAudioFocusChangeListener(focus)
            switch.unregisterAudioDeviceChangeListener(changed)
        }
    }
}

private fun attributes(video: Boolean) =
    CallAttributesCompat(
        displayName = "Huly call",
        address = Uri.fromParts("sip", "office", null),
        direction = CallAttributesCompat.DIRECTION_OUTGOING,
        callType = if (video) CallAttributesCompat.CALL_TYPE_VIDEO_CALL else CallAttributesCompat.CALL_TYPE_AUDIO_CALL,
        callCapabilities = 0,
    )

internal suspend fun Meeting.withCallFocus(
    context: Context,
    block: suspend (CallControlScope?) -> Unit,
) {
    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELECOM)) {
        block(null)
        return
    }
    val manager = CallsManager(context)
    manager.registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE or CallsManager.CAPABILITY_SUPPORTS_VIDEO_CALLING)
    manager.addCall(
        attributes(video),
        onAnswer = {},
        onDisconnect = { hangUp() },
        onSetActive = {},
        onSetInactive = { hangUp() },
    ) {
        val control = this
        launch {
            try {
                block(control)
            } finally {
                withContext(NonCancellable) {
                    withTimeoutOrNull(DISCONNECT_TIMEOUT) {
                        control.disconnect(DisconnectCause(DisconnectCause.LOCAL))
                    }
                }
            }
        }
    }
}
