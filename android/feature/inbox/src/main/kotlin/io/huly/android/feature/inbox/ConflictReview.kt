// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.inbox

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.huly.android.core.enginebridge.SyncConflict

@Composable
fun ConflictReview(
    conflict: SyncConflict,
    connected: Boolean,
    busy: Boolean,
    resolve: (String) -> Unit,
) {
    var reviewing by remember(conflict.transaction) { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Sync paused. Another edit overlaps yours.", Modifier.weight(1f))
        TextButton(onClick = { reviewing = true }) { Text("Review") }
    }
    if (reviewing) {
        AlertDialog(
            onDismissRequest = { reviewing = false },
            title = { Text("Review queued changes") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    item {
                        Text(
                            "Copy anything you want to keep. Discard removes all unsent edits below together. " +
                                "Changes already saved on the server stay there.",
                        )
                    }
                    items(conflict.edits, key = { it.id }, contentType = { "edit" }) { edit ->
                        Column(Modifier.padding(top = 12.dp)) {
                            Text(edit.title, style = MaterialTheme.typography.titleSmall)
                            SelectionContainer { Text(listOf(edit.id, edit.change).joinToString("\n")) }
                        }
                    }
                    if (!connected) item { Text("Reconnect to verify delivery before discarding.") }
                }
            },
            dismissButton = { TextButton(onClick = { reviewing = false }) { Text("Keep queued") } },
            confirmButton = {
                TextButton(
                    enabled = connected && !busy,
                    onClick = {
                        reviewing = false
                        resolve(conflict.transaction)
                    },
                ) { Text("Discard local edits", color = MaterialTheme.colorScheme.error) }
            },
        )
    }
}
