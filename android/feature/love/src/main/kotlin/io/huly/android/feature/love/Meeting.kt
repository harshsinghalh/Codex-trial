// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.telecom.CallControlScope
import io.huly.android.core.enginebridge.Accounts
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.enginebridge.withOfficeCall
import io.huly.android.nativebridge.OfficeAdmission
import io.huly.android.nativebridge.OfficeCall
import io.livekit.android.AudioOptions
import io.livekit.android.ConnectOptions
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.RoomOptions
import io.livekit.android.audio.NoAudioHandler
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.participant.VideoTrackPublishDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.UUID

private const val RECHECK_INTERVAL = 12000L
private const val JOIN_TIMEOUT = 35000L

/** Cached records only control visibility. Rust checks current server authorization before joining. */
internal fun Record.videoMode(access: Int = 0): Boolean? {
    val value = JSONObject(json)
    val shared = type == ROOM && id != "love:ids:Reception"
    val publicRoom = shared && !value.has("person") && !value.optBoolean("archived")
    val valid =
        value.opt("access") == access && access in 0..1 && (value.opt("width") as? Int ?: 0) > 0 && title.isNotBlank()
    if (!publicRoom || !valid) return null
    return when (value.opt("type")) {
        0 -> true
        1 -> false
        else -> null
    }
}

@Stable
internal class Meeting(
    private val client: Collaboration,
    val profile: Profile,
    val space: Space,
    val source: Record,
    val video: Boolean,
    val approvalHandle: () -> OfficeAdmission? = { null },
) {
    val id = UUID.randomUUID().toString()
    val audio = SoundRoutes()
    var media by mutableStateOf<MediaControls?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
    var status by mutableStateOf("Connecting")
        private set
    private var terminate: (() -> Unit)? = null
    private var stopped = false

    fun hangUp() {
        stopped = true
        status = "Leaving"
        terminate?.invoke()
    }

    suspend fun run(
        context: Context,
        foreground: (Boolean) -> Unit,
    ) {
        if (stopped) return
        val owner = currentCoroutineContext().job
        terminate = { owner.cancel() }
        client.withOfficeCall(space.id, source.id, video, approvalHandle()) { call ->
            val socket = call.signalingUrl()
            val transport = withContext(Dispatchers.IO) { Accounts(context).discovery(profile).signalingClient(socket) }
            withCallFocus(context) { control ->
                val audioOptions =
                    control?.let {
                        AudioOptions(
                            audioHandler = NoAudioHandler(),
                            disableCommunicationModeWorkaround = true,
                        )
                    }
                val room =
                    LiveKit.create(
                        context,
                        RoomOptions(
                            adaptiveStream = true,
                            dynacast = true,
                            videoTrackPublishDefaults = VideoTrackPublishDefaults(simulcast = true),
                        ),
                        LiveKitOverrides(okHttpClient = transport, audioOptions = audioOptions),
                    )
                try {
                    withContext(Dispatchers.IO) { call.checkAccess() }
                    join(room, call, control, foreground)
                } finally {
                    media = null
                    room.release()
                    transport.connectionPool.evictAll()
                }
            }
        }
    }

    private suspend fun join(
        room: Room,
        call: OfficeCall,
        control: CallControlScope?,
        foreground: (Boolean) -> Unit,
    ) {
        val connect: suspend () -> Unit = {
            coroutineScope {
                val controls = MediaControls(this@Meeting, room, this, foreground)
                launch {
                    room.events.collect { event ->
                        when (event) {
                            is RoomEvent.Disconnected, is RoomEvent.FailedToConnect -> error("Room unavailable")
                            is RoomEvent.Reconnecting -> status = "Reconnecting"
                            is RoomEvent.Reconnected -> status = "Connected"
                            is RoomEvent.TrackSubscriptionFailed -> notice = "A track could not be received"
                            else -> Unit
                        }
                        controls.refresh(room, event is RoomEvent.Reconnected)
                    }
                }
                withTimeout(JOIN_TIMEOUT) {
                    room.connect(call.signalingUrl(), call.takeToken(), ConnectOptions(autoSubscribe = false))
                }
                controls.refresh(room, true)
                media = controls
                status = "Connected"
                launch(Dispatchers.IO) {
                    while (true) {
                        delay(RECHECK_INTERVAL)
                        call.checkAccess()
                    }
                }
                try {
                    awaitCancellation()
                } finally {
                    room.disconnect()
                }
            }
        }
        if (control == null) {
            audio.fallback(checkNotNull(room.audioSwitchHandler), ::hangUp, connect)
        } else {
            audio.telecom(
                control,
                { media?.systemMute() },
                { notice = "Audio output unavailable" },
                connect,
            )
        }
    }
}
