// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.documents

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.huly.android.core.editor.DocumentEditor
import io.huly.android.core.editor.DocumentImage
import io.huly.android.core.enginebridge.Block
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.EditorAction
import io.huly.android.core.enginebridge.EditorFrame
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.WorkspaceData
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
fun DocumentScreen(
    item: Record,
    rows: PersistentList<Record>,
    data: WorkspaceData,
    frame: EditorFrame,
    submit: (EditorAction) -> Unit,
    navigate: (String?) -> Unit,
    watch: io.huly.android.core.editor.EditorWatch,
    openRelated: (Query) -> Unit,
) {
    val path = remember(rows, item) { ancestry(item.entry(), rows.map(Record::entry).toPersistentList()) }
    var history by remember(item.id) { mutableStateOf(false) }
    var details by remember(item.id) { mutableStateOf<String?>(null) }
    val content = frame.takeIf { it.document == item.id } ?: EditorFrame(item.id)
    val locked = (JSONObject(item.json).opt("lockedBy") as? String)?.isNotBlank() == true
    DocumentEditor(
        title = item.title,
        watch = watch,
        media = data,
        frame = if (locked) content.copy(writable = false) else content,
        submit = submit,
        open = openRelated,
        image = { file, alt -> DocumentImage(file, alt, data) },
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick = { navigate(null) }) { Text("Documents") }
            path.forEach { ancestor ->
                TextButton(onClick = { navigate(ancestor.id) }) { Text(ancestor.record.title) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick = { history = true }) { Text("History") }
            if (!locked) RenameDocument(item, data) { details = it }
            content.root?.let { ExportButtons(item.title, it) { message -> details = message } }
        }
    }
    if (history) History(item, data) { history = false }
    details?.let { Information(it) { details = null } }
}

@Composable
private fun RenameDocument(
    item: Record,
    data: WorkspaceData,
    report: (String?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var rename by remember { mutableStateOf(false) }
    var name by remember(item) { mutableStateOf(item.title) }
    TextButton(onClick = { rename = true }) { Text("Rename") }
    if (rename) {
        AlertDialog(
            onDismissRequest = { rename = false },
            title = { Text("Rename document") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Title") }) },
            confirmButton = {
                Button(onClick = {
                    rename = false
                    scope.launch {
                        safeAction(report) {
                            data.write(
                                Change(
                                    item.id,
                                    item.type,
                                    item.entry().space,
                                    JSONObject().put("title", name.trim()).toString(),
                                ),
                            )
                        }
                    }
                }, enabled = name.isNotBlank()) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ExportButtons(
    title: String,
    root: Block,
    report: (String?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun save(
        uri: android.net.Uri?,
        pdf: Boolean,
    ) {
        if (uri == null) return
        scope.launch {
            safeAction(report) {
                withContext(Dispatchers.IO) {
                    val content = "# $title\n\n" + root.markdown()
                    require(uri.scheme == "content")
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
                        if (pdf) writePdf(content, it) else it.write(content.toByteArray())
                    }
                }
                report("Document exported.")
            }
        }
    }
    val markdown =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { save(it, false) }
    val pdf =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { save(it, true) }
    TextButton(onClick = { markdown.launch("$title.md") }) { Text("Markdown") }
    TextButton(onClick = { pdf.launch("$title.pdf") }) { Text("PDF") }
}

@Composable
private fun Information(
    value: String,
    close: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        text = { SelectionContainer { Text(value, Modifier.verticalScroll(rememberScrollState())) } },
        confirmButton = { TextButton(onClick = close) { Text("Close") } },
    )
}

@Composable
private fun History(
    item: Record,
    data: WorkspaceData,
    close: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var snapshots by remember { mutableStateOf(persistentListOf<Record>()) }
    var message by remember { mutableStateOf<String?>("Retrieving history") }
    LaunchedEffect(item.id) {
        safeAction({ message = it }) {
            val filter = JSONObject().put("attachedTo", item.id).toString()
            snapshots = data.query(Query(SNAPSHOT, filter, """{"sort":{"createdOn":-1}}"""))
            if (snapshots.isEmpty()) message = "No snapshots available."
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Document history") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                snapshots.forEach { record ->
                    TextButton(onClick = {
                        scope.launch {
                            safeAction({ message = it }) {
                                val source = JSONObject(record.json).getString(CONTENT_FIELD)
                                message = readable(JSONObject(data.history(item, source)))
                            }
                        }
                    }) { Text(record.title) }
                }
                message?.let { SelectionContainer { Text(it) } }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Close") } },
    )
}

private const val CONTENT_FIELD = "content"

internal fun readable(node: JSONObject): String {
    val children = node.optJSONArray(CONTENT_FIELD) ?: return node.optString("text")
    val pieces = (0 until children.length()).map { readable(children.getJSONObject(it)) }
    return pieces.joinToString(if (node.optString("type") == "doc") "\n\n" else "")
}
