// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import android.media.MediaDataSource
import android.media.MediaPlayer
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleStartEffect
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.enginebridge.Collaboration
import kotlinx.coroutines.delay

internal fun audioSource(bytes: ByteArray): MediaDataSource = AudioBytes(bytes)

private class AudioBytes(
    private val bytes: ByteArray,
) : MediaDataSource() {
    override fun getSize(): Long = bytes.size.toLong()

    override fun readAt(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        size: Int,
    ): Int {
        if (position < 0 || position >= bytes.size) return -1
        val start = position.toInt()
        val count = minOf(size, bytes.size - start)
        bytes.copyInto(buffer, offset, start, start + count)
        return count
    }

    override fun close() = Unit
}

private const val SEEK_TICK = 150L

@Stable
private class Playback {
    var active by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var position by mutableIntStateOf(0)
    private var audio: MediaPlayer? = null
    val duration: Int get() = audio?.duration?.coerceAtLeast(1) ?: 1

    fun close() {
        audio?.release()
        audio = null
        active = false
        ready = false
        loading = false
        position = 0
    }

    fun sample() {
        position = audio?.currentPosition ?: 0
    }

    fun seek(value: Float) {
        position = value.toInt()
        audio?.seekTo(position)
    }

    fun toggle() {
        if (active) audio?.pause() else audio?.start()
        active = !active
    }

    fun play(bytes: ByteArray) {
        val next = MediaPlayer()
        audio = next
        next.setOnPreparedListener {
            if (it === audio) {
                ready = true
                loading = false
                toggle()
            }
        }
        next.setOnCompletionListener {
            active = false
            position = 0
        }
        next.setOnErrorListener { _, _, _ ->
            close()
            failed = true
            true
        }
        failed = false
        loading = true
        var started = false
        try {
            next.setDataSource(audioSource(bytes))
            next.prepareAsync()
            started = true
        } finally {
            if (!started) close()
        }
    }
}

@Composable
internal fun VoicePlayer(
    file: String,
    client: Collaboration,
) {
    val audio = remember(file) { Playback() }
    val work = rememberOperations()
    var visible by remember { mutableStateOf(false) }
    LifecycleStartEffect(file) {
        visible = true
        onStopOrDispose {
            visible = false
            audio.close()
        }
    }
    LaunchedEffect(audio.active) {
        while (audio.active) {
            audio.sample()
            delay(SEEK_TICK)
        }
    }
    work.Feedback()
    if (audio.failed) Text("Unable to decode this voice note.")
    Row {
        TextButton(enabled = !work.busy && !audio.loading, onClick = {
            if (audio.ready) {
                audio.toggle()
            } else {
                work.run("Audio unavailable") {
                    val bytes = client.audio(file)
                    if (visible) audio.play(bytes)
                }
            }
        }) { Text(if (audio.active) "Pause" else "Play voice note") }
        if (audio.ready) {
            Slider(
                audio.position.toFloat(),
                audio::seek,
                Modifier.weight(1f),
                valueRange = 0f..audio.duration.toFloat(),
            )
        }
    }
}
