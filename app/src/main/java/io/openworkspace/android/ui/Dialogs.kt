package io.openworkspace.android.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import io.openworkspace.android.*
import io.openworkspace.android.data.*

/** Forms stay inside the activity. No separate Android dialog window, dim surface or focus handoff. */
@Composable fun WorkspacePanel(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null
) {
    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Tool("Back", "Go back", onDismissRequest)
                Box(Modifier.weight(1f).padding(horizontal = 6.dp).semantics { heading() }) {
                    ProvideTextStyle(MaterialTheme.typography.titleLarge) { title() }
                }
            }
            Panel(Modifier.fillMaxWidth()) {
                text()
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    confirmButton()
                    dismissButton?.invoke()
                }
            }
        }
    }
}

private val kinds = mapOf("doc" to "Doc", "sheet" to "Sheet", "smartdoc" to "Smart Doc", "slide" to "Slides", "base" to "Smart Table", "board" to "Whiteboard")

@Composable fun Details(m: WorkspaceModel, row: Item, download: () -> Unit) {
    val page = m.page
    val ops = m.ops
    val busy by m.app.transfers.ready.collectAsState()
    WorkspacePanel(onDismissRequest = m::dismissPanel, title = { Text(row.title, maxLines = 4) }, text = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (row.detail.isNotEmpty())Text(row.detail)
            row.body?.let { Text(it) }
            if (row.type == "protected")Text("Open this protected conversation in the web app.")
            MoreActions(m, row)
            if (row.role != null && page.filter != FileFilter.Trash) {
                if ((row.type in kinds || row.type == "pdf") && Op.Editor in ops) {
                    if (row.editable)Action("Open editor") { m.open(row, false) }
                    OutlinedButton({ m.open(row, true) }) { Text("Open read only") }
                } else if (row.type == "upload" && Op.Read in ops) {
                    Action("Save a copy", !busy) { download() }
                    if (busy)Text("Wait for your upload to finish before saving a copy.")
                } else if (row.type !in listOf("folder", "project")) {
                    Text("Open this file in the web workspace.")
                }
                if (Op.Access in ops) {
                    OutlinedButton(onClick = { m.go(Page(Area.Access, row.id, writable = row.role == "manager", extra = row.title)) }) {
                        Text("Manage access")
                    }
                }
            }
            if (page.area == Area.Tasks && row.editable && row.type in setOf("open", "done")) {
                val done = row.type == "done"
                val op = if (done)Op.Reopen else Op.Complete
                val name = if (done)"Reopen task" else "Mark complete"
                if (op in ops)Action(name) {
                    val summary = if (!done && (row.task?.steps ?: 0) > 0)
                        row.title + ". Any open subtasks will stay open." else row.title
                    m.action(Prompt(op, name, row.id, confirm = summary))
                }
            }
            if (page.area == Area.Inbox && row.type in listOf("read", "unread") && Op.MarkRead in ops) {
                val mark = if (row.type == "read")"unread" else "read"
                Action("Mark as $mark") {
                    m.action(Prompt(Op.MarkRead, "Mark as $mark?", row.id, mark, confirm = row.title))
                }
            }
        }
    }, confirmButton = { TextButton(m::dismissPanel) { Text("Close") } })
}

@Composable fun EditDialog(m: WorkspaceModel, p: Prompt) {
    fun cancel() = m.dismissPanel()
    WorkspacePanel(onDismissRequest = ::cancel, title = { Text(p.title) }, text = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (p.confirm != null) {
                Text(p.confirm)
            } else {
                if (p.op == Op.CreateDoc) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        kinds.forEach { (id, name) ->
                            FilterChip(
                                selected = p.extra == id,
                                onClick = { m.prompt = p.copy(extra = id, change = null) },
                                label = { Text(name) },
                                enabled = !m.busy
                            )
                        }
                    }
                }
                OutlinedTextField(
                    p.value,
                    {
                        m.prompt = p.copy(value = it.limitForInput(when (p.op) {
                            Op.Send -> 4000
                            Op.AddTask, Op.UpdateTask -> 1024
                            else -> 200
                        }), change = null)
                        m.warning = null
                    },
                    Modifier.fillMaxWidth(),
                    enabled = !m.busy,
                    singleLine = p.op != Op.Send,
                    maxLines = if (p.op == Op.Send)7 else 1,
                    label = {
                        Text(
                            when (p.op) {
                                Op.Send -> "Message"
                                Op.AddTask, Op.UpdateTask -> if (p.extra == "due") "Due date (YYYY-MM-DD)" else "Task title"
                                Op.CreateList, Op.RenameList -> "List name"
                                Op.DraftMail -> "Subject"
                                Op.CreateEvent, Op.CreateProject, Op.CreateForm, Op.CreateMeeting -> "Title"
                                else -> "Name"
                            }
                        )
                    }
                )
                val label = when (p.op) {
                    Op.AddTask -> "Notes (optional)"
                    Op.UpdateTask -> if (p.extra == "edit") "Notes (optional)" else null
                    Op.DraftMail -> "Message"
                    Op.CreateContact -> "Email (optional)"
                    Op.CreateEvent -> "All-day date (YYYY-MM-DD)"
                    else -> null
                }
                if (label != null) {
                    OutlinedTextField(p.secondary, {
                        m.prompt = p.copy(secondary = it.limitForInput(when (p.op) {
                            Op.DraftMail -> 20000
                            Op.AddTask, Op.UpdateTask -> 8192
                            else -> 254
                        }), change = null)
                        m.warning = null
                    }, Modifier.fillMaxWidth(), enabled = !m.busy, label = { Text(label) }, singleLine = p.op !in setOf(Op.DraftMail, Op.UpdateTask, Op.AddTask), maxLines = 8)
                }
                if (p.op == Op.Send) {
                    Dictation(m)
                    TextButton({ m.draft(true) }, enabled = !m.busy && p.value.isNotBlank()) { Text("Keep draft on device") }
                    TextButton({ m.draft(false) }, enabled = !m.busy) { Text("Discard draft") }
                }
            }
            m.warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (m.busy)LinearProgressIndicator()
        }
    }, confirmButton = {
        Button(onClick = m::submit, enabled = !m.busy && (p.confirm != null || p.value.isNotBlank())) {
            Text(
                if (p.change != null) {
                    "Retry"
                } else {
                    when (p.op) {
                        Op.Grant -> "Share"
                        Op.DraftMail -> "Save draft"
                        Op.Trash -> "Move to Trash"
                        Op.Revoke -> "Remove access"
                        Op.Send -> "Send"
                        Op.CreateDoc, Op.Folder, Op.AddTask, Op.CreateList -> "Create"
                        Op.DeleteTask -> "Delete task"
                        Op.AcceptTask -> "Accept task"
                        Op.DeclineTask -> "Decline task"
                        else -> "Confirm"
                    }
                }
            )
        }
    }, dismissButton = { TextButton(::cancel, enabled = !m.busy) { Text("Cancel") } })
}
