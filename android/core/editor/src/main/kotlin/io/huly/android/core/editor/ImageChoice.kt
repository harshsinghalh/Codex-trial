// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.huly.android.core.enginebridge.WorkspaceData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Immutable
internal class ImageChoice(
    val reviewing: Boolean,
    val launch: () -> Unit,
)

@Composable
internal fun rememberDeviceImage(
    media: WorkspaceData,
    connected: Boolean,
    choose: (ResourceItem) -> Unit,
): ImageChoice {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var preview by remember { mutableStateOf<EditorPhoto?>(null) }
    var reading by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null) {
                reading = true
                scope.launch {
                    preview = photoResult { context.readPhoto(uri) }
                    invalid = preview == null
                    reading = false
                }
            }
        }
    val photo = preview
    when {
        reading ->
            AlertDialog(
                onDismissRequest = {},
                text = {
                    Column {
                        Text(stringResource(R.string.editor_photo_reading))
                        LinearProgressIndicator()
                    }
                },
                confirmButton = {},
            )
        invalid ->
            AlertDialog(
                onDismissRequest = { invalid = false },
                text = { Text(stringResource(R.string.editor_photo_invalid)) },
                confirmButton = {
                    TextButton(onClick = { invalid = false }) { Text(stringResource(R.string.editor_close)) }
                },
            )
        photo != null ->
            ReviewPhoto(photo, connected, { preview = null }) { label ->
                photo.send(context.cacheDir, label, media::uploadImage).also(choose)
            }
    }
    return ImageChoice(reading || invalid || photo != null) {
        try {
            picker.launch(arrayOf("image/jpeg", "image/png", "image/webp"))
        } catch (_: ActivityNotFoundException) {
            invalid = true
        }
    }
}

private suspend fun <T> photoResult(action: suspend () -> T): T? =
    try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

@Stable
internal fun interface PhotoUpload {
    suspend fun upload(label: String)
}

@Composable
internal fun ReviewPhoto(
    photo: EditorPhoto,
    connected: Boolean,
    dismiss: () -> Unit,
    send: PhotoUpload,
) {
    var alt by remember(photo) { mutableStateOf("") }
    var busy by remember(photo) { mutableStateOf(false) }
    var failed by remember(photo) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = dismiss,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Image(photo.preview(), alt, Modifier.fillMaxWidth().heightIn(max = 200.dp))
                Text(stringResource(R.string.editor_photo_notice))
                OutlinedTextField(
                    value = alt,
                    onValueChange = { if (it.length <= DESCRIPTION_LIMIT && it.none(Char::isISOControl)) alt = it },
                    singleLine = true,
                    enabled = !busy,
                    label = { Text(stringResource(R.string.editor_photo_alt)) },
                )
                if (busy) LinearProgressIndicator()
                if (failed) Text(stringResource(R.string.editor_photo_failed))
                if (!connected) Text(stringResource(R.string.editor_photo_offline))
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.editor_cancel)) } },
        confirmButton = {
            TextButton(
                enabled = connected && alt.isNotBlank() && !busy,
                onClick = {
                    if (!busy) {
                        busy = true
                        failed = false
                        scope.launch {
                            failed = photoResult { send.upload(alt.trim()) } == null
                            busy = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.editor_photo_send)) }
        },
    )
}
