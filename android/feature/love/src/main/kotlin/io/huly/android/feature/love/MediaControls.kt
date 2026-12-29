// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import android.content.Intent
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.RemoteTrackPublication
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import io.livekit.android.room.track.screencapture.ScreenCaptureParams
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Immutable
internal data class Tile(
    val key: String,
    val name: String,
    val speaking: Boolean,
    val muted: Boolean,
    val sharing: Boolean,
    val local: Boolean,
)

internal fun receive(
    kind: Track.Kind,
    audioOnly: Boolean,
): Boolean = kind == Track.Kind.AUDIO || (kind == Track.Kind.VIDEO && !audioOnly)

private fun Participant.sending(source: Track.Source) =
    getTrackPublication(source)?.let { !it.muted && it.track != null } == true

private fun Participant.tiles(
    local: Boolean,
    audioOnly: Boolean,
): List<Tile> {
    val label = if (local) "You" else name?.takeIf { it.isNotBlank() } ?: "Participant"
    val micOff = !sending(Track.Source.MICROPHONE)
    val base = Tile(sid.value, label, isSpeaking, micOff, false, local)
    if (audioOnly) return listOf(base)
    val videos = trackPublications.values.filter { it.track is VideoTrack && !it.muted }
    return videos
        .map {
            base.copy(
                key = it.sid,
                sharing = it.source == Track.Source.SCREEN_SHARE,
            )
        }.ifEmpty { listOf(base) }
}

/** Serialize input switches with platform mutes on the call's main-thread scope. */
private fun mediaDispatcher(
    room: Room,
    scope: CoroutineScope,
): (suspend Room.() -> Unit) -> Unit {
    val lock = Mutex()
    return { action ->
        scope.launch { lock.withLock { room.action() } }
    }
}

@Stable
internal class MediaControls(
    private val call: Meeting,
    room: Room,
    scope: CoroutineScope,
    private val foreground: (Boolean) -> Unit,
) {
    private val dispatch = mediaDispatcher(room, scope)
    val init: (TextureViewRenderer) -> Unit = room::initVideoRenderer
    var audioOnly by mutableStateOf(!call.video)
        private set
    var busy by mutableStateOf(false)
        private set
    var mic by mutableStateOf(false)
        private set
    var camera by mutableStateOf(false)
        private set
    var sharing by mutableStateOf(false)
        private set
    var tiles by mutableStateOf(persistentListOf<Tile>())
        private set
    private var videos by mutableStateOf(emptyMap<String, VideoTrack>())

    fun refresh(
        room: Room,
        force: Boolean = false,
    ) {
        val local = room.localParticipant
        val peers = room.remoteParticipants.values
        for (peer in peers) {
            peer.trackPublications.values.filterIsInstance<RemoteTrackPublication>().forEach { track ->
                val wanted = receive(track.kind, audioOnly)
                if (force || track.isDesired != wanted) track.setSubscribed(wanted)
            }
        }
        mic = local.sending(Track.Source.MICROPHONE)
        camera = local.sending(Track.Source.CAMERA)
        sharing = local.sending(Track.Source.SCREEN_SHARE)
        val people = peers.flatMap { it.tiles(false, audioOnly) } + local.tiles(true, audioOnly)
        tiles = people.sortedByDescending { it.sharing }.toPersistentList()
        videos =
            if (audioOnly) {
                emptyMap()
            } else {
                (peers + local)
                    .flatMap { it.trackPublications.values }
                    .mapNotNull { publication ->
                        (publication.track as? VideoTrack)?.takeUnless { publication.muted }?.let {
                            publication.sid to
                                it
                        }
                    }.toMap()
            }
    }

    fun videoFor(key: String): VideoTrack? = videos[key]

    private fun change(
        stopping: Boolean,
        action: suspend Room.() -> Unit,
    ) {
        if (busy) return
        busy = true
        dispatch {
            try {
                runCatching { action() }.onFailure {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (stopping) call.hangUp() else call.notice = "Could not enable this device. Check permissions."
                }
                refresh(this)
            } finally {
                busy = false
            }
        }
    }

    fun systemMute() {
        dispatch {
            if (localParticipant.sending(Track.Source.MICROPHONE)) check(localParticipant.setMicrophoneEnabled(false))
            refresh(this)
        }
    }

    fun microphone() =
        change(mic) {
            check(mic || !call.audio.muted)
            check(localParticipant.setMicrophoneEnabled(!mic))
            if (call.audio.muted) check(localParticipant.setMicrophoneEnabled(false))
        }

    fun camera(enabled: Boolean) =
        change(!enabled) {
            check(!enabled || !audioOnly)
            if (enabled) foreground(true)
            try {
                check(localParticipant.setCameraEnabled(enabled))
            } finally {
                if (!localParticipant.sending(Track.Source.CAMERA)) foreground(false)
            }
        }

    fun flip() =
        change(false) {
            val track = localParticipant.getTrackPublication(Track.Source.CAMERA)?.track
            check(camera && track is LocalVideoTrack)
            track.switchCamera()
        }

    fun share(data: Intent?) =
        change(data == null) {
            check(data == null || (!audioOnly && !sharing))
            val params = data?.let { ScreenCaptureParams(it, onStop = { dispatch { refresh(this) } }) }
            check(localParticipant.setScreenShareEnabled(data != null, params))
        }

    fun bandwidth() =
        change(!audioOnly) {
            check(call.video)
            if (!audioOnly) {
                check(localParticipant.setScreenShareEnabled(false))
                check(localParticipant.setCameraEnabled(false))
                if (camera) foreground(false)
            }
            audioOnly = !audioOnly
        }
}
