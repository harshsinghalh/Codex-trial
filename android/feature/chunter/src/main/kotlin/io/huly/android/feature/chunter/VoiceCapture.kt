// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import android.Manifest
import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.delay
import java.io.File
import java.io.IOException

private const val CAP = 1200
private const val POLL_MS = 100L
private const val PEAK = 32768f
private const val WAVES = 44
private const val RATE = 44100
private const val BITS = 96000

@Suppress("DEPRECATION")
private fun recorder(context: Context): MediaRecorder =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()

@Stable
internal interface VoiceCapture {
    val recording: Boolean
    val clip: ByteArray?
    val peaks: List<Float>
    val error: String?

    fun start(allowed: Boolean)

    fun release()

    fun discard()

    fun stop()

    fun sample()
}

private class PlatformRecording(
    private val context: Context,
) : VoiceCapture {
    private var file: File? = null
    private var writer: MediaRecorder? = null
    override var recording by mutableStateOf(false)
        private set
    override var error by mutableStateOf<String?>(null)
        private set
    override var clip by mutableStateOf<ByteArray?>(null)
        private set
    override var peaks by mutableStateOf(emptyList<Float>())
        private set

    override fun start(allowed: Boolean) {
        if (!allowed) {
            error = "Microphone permission denied."
            return
        }
        error = null
        peaks = emptyList()
        try {
            val dest = File.createTempFile("note-", ".m4a", context.cacheDir)
            file = dest
            val audio = recorder(context)
            writer = audio
            audio.setAudioSource(MediaRecorder.AudioSource.MIC)
            audio.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            audio.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            audio.setAudioSamplingRate(RATE)
            audio.setAudioEncodingBitRate(BITS)
            audio.setOutputFile(dest.absolutePath)
            audio.prepare()
            audio.start()
            recording = true
        } catch (_: IOException) {
            failed()
        } catch (_: RuntimeException) {
            failed()
        }
    }

    private fun failed() {
        discard()
        error = "Could not record audio. Check the microphone and retry."
    }

    override fun sample() {
        try {
            peaks = (peaks + (writer?.maxAmplitude ?: 0) / PEAK).takeLast(WAVES)
        } catch (_: IllegalStateException) {
            failed()
        }
    }

    override fun stop() {
        try {
            writer?.stop()
            clip = file?.readBytes()
        } catch (
            _: RuntimeException,
        ) {
            error = "Recording was interrupted. Try again."
        } catch (
            _: IOException,
        ) {
            error = "Unable to read the recording."
        } finally {
            release()
        }
    }

    override fun release() {
        recording = false
        writer?.release()
        writer = null
        file?.delete()
        file = null
    }

    override fun discard() {
        release()
        clip = null
        error = null
    }
}

@Composable
internal fun rememberCapture(): VoiceCapture {
    val context = LocalContext.current.applicationContext
    val capture = remember(context) { PlatformRecording(context) }
    LifecycleStartEffect(capture) { onStopOrDispose { capture.release() } }
    LaunchedEffect(capture.recording) {
        if (capture.recording) {
            repeat(CAP) {
                delay(POLL_MS)
                capture.sample()
            }
            if (capture.recording) capture.stop()
        }
    }
    return capture
}

@Composable
internal fun VoiceControl(
    voice: VoiceCapture,
    enabled: Boolean,
) {
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), voice::start)
    if (voice.recording) {
        val color = MaterialTheme.colorScheme.primary
        Canvas(Modifier.width(84.dp).height(38.dp)) {
            val step = size.width / WAVES
            voice.peaks.forEachIndexed { index, level ->
                val half = size.height * level / 2
                val x = index * step
                drawLine(color, Offset(x, center.y - half), Offset(x, center.y + half), step / 2)
            }
        }
        TextButton(onClick = voice::stop) { Text("Stop") }
    } else if (voice.clip != null) {
        TextButton(onClick = voice::discard, enabled = enabled) { Text("Discard audio") }
    } else {
        TextButton(
            onClick = { permission.launch(Manifest.permission.RECORD_AUDIO) },
            enabled = enabled,
        ) { Text("Record") }
    }
}
