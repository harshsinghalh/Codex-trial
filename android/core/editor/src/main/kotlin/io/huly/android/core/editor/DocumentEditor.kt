// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.huly.android.core.enginebridge.EditorAction
import io.huly.android.core.enginebridge.EditorFrame
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Selection
import io.huly.android.core.enginebridge.WorkspaceData

@Composable
fun DocumentEditor(
    title: String,
    frame: EditorFrame,
    submit: (EditorAction) -> Unit,
    open: (Query) -> Unit,
    image: @Composable (String, String) -> Unit,
    watch: EditorWatch? = null,
    media: WorkspaceData? = null,
    header: @Composable () -> Unit,
) {
    val book = remember(frame.document, watch) { LinkBook() }
    LaunchedEffect(book) { if (watch != null) book.observe(watch) }
    val root = frame.root
    var picker by remember(frame.document, frame.writable, media) { mutableStateOf<PickRequest?>(null) }
    var selection by remember(frame.document) { mutableStateOf<Selection?>(null) }
    val active = selection?.let { root?.find(it.block) }
    val controls =
        Controls(
            frame.writable,
            frame.peers,
            selection,
            active,
            submit,
            {
                selection = it
                submit(EditorAction.Cursor(it))
            },
            open,
            book,
            watch,
            { picker = it },
            frame.consumed,
            remember(frame.document, watch) { HighlightCache() },
            frame.head,
        )
    val request = picker
    if (request != null && watch != null && frame.writable) {
        EditorPicker(request, frame, watch, media, { picker = null }, submit)
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        LazyColumn(
            Modifier
                .weight(1f)
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "heading", contentType = "heading") {
                header()
                Text(title, Modifier.padding(bottom = 20.dp), style = MaterialTheme.typography.headlineLarge)
            }
            if (root == null) {
                item(key = "load", contentType = "load") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            } else {
                items(root.children, key = { it.id }, contentType = { it.kind }) { block ->
                    RenderBlock(block, controls, image)
                }
            }
        }
        SaveStatus(frame)
        if (frame.writable && root != null) EditorBar(controls)
    }
}

@Composable
private fun EditorPicker(
    request: PickRequest,
    frame: EditorFrame,
    watch: EditorWatch,
    media: WorkspaceData?,
    cancel: () -> Unit,
    submit: (EditorAction) -> Unit,
) {
    key(frame.document, media, request) {
        ResourcePicker(request, watch, cancel, media, frame.connected) {
            cancel()
            submit(it.insertion(request.point).copy(document = frame.document))
        }
    }
}

@Composable
private fun SaveStatus(frame: EditorFrame) {
    val label =
        when {
            !frame.writable -> stringResource(R.string.editor_readonly)
            frame.head > frame.confirmed -> stringResource(R.string.editor_pending)
            !frame.connected -> stringResource(R.string.editor_offline)
            frame.head == 0L -> stringResource(R.string.editor_connected)
            else -> stringResource(R.string.editor_synced)
        }
    Text(frame.problem ?: label, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
}
