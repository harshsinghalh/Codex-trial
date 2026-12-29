// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Record
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow

@Composable
fun AttachmentPdf(
    attachment: Record,
    person: String,
    client: Collaboration,
    close: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    var path by remember(attachment, person, client) { mutableStateOf<String?>(null) }
    var failed by remember(attachment, person, client) { mutableStateOf(false) }
    LaunchedEffect(attachment, person, client) {
        channelFlow {
            client.previewPdf(attachment, person, context.cacheDir) {
                send(it)
                awaitCancellation()
            }
        }.catch { failed = true }.collect { path = it }
    }
    val current = path
    if (current == null) {
        Dialog(onDismissRequest = close) {
            Surface(shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(16.dp)) {
                    Text(if (failed) "Unable to open the PDF. Check access and storage." else "Opening PDF…")
                    TextButton(onClick = close) { Text(if (failed) "Close" else "Cancel") }
                }
            }
        }
    } else {
        ViewerDialog(attachment.title, "application/pdf", current, close)
    }
}
