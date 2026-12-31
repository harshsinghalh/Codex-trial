package io.openworkspace.android.ui

import android.Manifest
import android.content.Intent
import android.os.*
import android.speech.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import io.openworkspace.android.WorkspaceModel
import io.openworkspace.android.data.*
import kotlinx.coroutines.*

@Composable
fun Dictation(m: WorkspaceModel) {
    val context = LocalContext.current
    val session = m.repo?.session ?: return
    if (Build.VERSION.SDK_INT < 31 || Op.Voice !in m.ops || !remember(context) { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) })return
    val voice = remember(session) { Voice(session) }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var interim by remember { mutableStateOf("") }
    var task by remember { mutableStateOf<Job?>(null) }
    var permissionPending by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionPending = false
        if (!granted) {
            status = "Microphone access denied. You can keep typing."
        } else if (m.foreground && m.prompt?.op == Op.Send && !m.busy) {
            task = scope.launch {
                var ticket: VoiceTicket? = null
                var speech: SpeechRecognizer? = null
                var result = "cancelled"
                var started = 0L
                try {
                    status = "Checking voice access…"
                    withContext(NonCancellable + Dispatchers.IO) { ticket = voice.start() }
                    ensureActive()
                    val sessionInfo = checkNotNull(ticket)
                    if (!m.foreground || m.prompt?.op != Op.Send || m.busy)return@launch
                    val done = CompletableDeferred<String?>()
                    val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    speech = recognizer
                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            status = "Listening on this device…"
                        }
                        override fun onBeginningOfSpeech() = Unit
                        override fun onRmsChanged(rmsdB: Float) = Unit
                        override fun onBufferReceived(buffer: ByteArray?) = Unit
                        override fun onEndOfSpeech() {
                            status = "Recognizing speech…"
                        }
                        override fun onEvent(eventType: Int, params: Bundle?) = Unit
                        override fun onError(error: Int) {
                            status = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech recognized."
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone access denied."
                                else -> "On-device dictation stopped. Check your language pack."
                            }
                            done.complete(null)
                        }
                        override fun onResults(results: Bundle?) {
                            done.complete(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
                        }
                        override fun onPartialResults(partialResults: Bundle?) {
                            if (!done.isCompleted)interim = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        }
                    })
                    started = SystemClock.elapsedRealtime()
                    recognizer.startListening(
                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, sessionInfo.language)
                    )
                    val text = withTimeoutOrNull(sessionInfo.limit * 1000L) { done.await() }
                    val current = m.prompt
                    if (!text.isNullOrBlank() && current?.op == Op.Send && m.foreground && !m.busy) {
                        m.prompt = current.copy(value = listOf(current.value, text).filter { it.isNotBlank() }.joinToString(" ").take(4000), change = null)
                        status = "Review your message before sending."
                        result = "reviewed"
                    } else if (!done.isCompleted) {
                        status = "Time limit reached. Your draft is unchanged."
                        result = "limit"
                    } else {
                        result = "failed"
                    }
                } catch (e: CancellationException) {
                    status = "Dictation stopped."
                    throw e
                } catch (_: Exception) {
                    result = "failed"
                    status = "Couldn’t start on-device dictation. Your draft is unchanged."
                } finally {
                    speech?.cancel()
                    speech?.destroy()
                    interim = ""
                    val seconds = if (started == 0L)0.0 else (SystemClock.elapsedRealtime() - started) / 1000.0
                    ticket?.let { withContext(NonCancellable + Dispatchers.IO) { runCatching { voice.end(it, result, seconds) } } }
                    task = null
                }
            }
        }
    }
    LaunchedEffect(m.foreground, m.busy) { if (!m.foreground || m.busy)task?.cancel() }
    DisposableEffect(session) { onDispose { task?.cancel() } }
    Text("On-device dictation uses the microphone. Audio stays on this device.", style = MaterialTheme.typography.bodySmall)
    if (task != null) {
        TextButton({ task?.cancel() }) { Text("Stop dictation") }
    } else {
        TextButton({
            task = scope.launch {
                try {
                    if (withContext(Dispatchers.IO) { voice.available() } && m.foreground) {
                        permissionPending = true
                        permission.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        status = "On-device recognition is unavailable under your workspace settings."
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    status = "Couldn’t check workspace voice settings."
                } finally {
                    task = null
                }
            }
        }, enabled = !m.busy && !permissionPending) { Text("Dictate on device") }
    }
    if (status.isNotBlank())Text(status)
    if (interim.isNotBlank())Text(interim)
}
