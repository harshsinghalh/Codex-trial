package io.openworkspace.android.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.openworkspace.android.*
import io.openworkspace.android.data.*

fun creation(area: Area, id: String?) = when (area) {
    Area.Calendar -> Prompt(Op.CreateEvent, "Add all-day event", secondary = java.time.LocalDate.now().toString())
    Area.People -> Prompt(Op.CreateContact, "New contact")
    Area.Projects -> Prompt(Op.CreateProject, "New project")
    Area.Forms -> Prompt(Op.CreateForm, "Create form")
    Area.Sites -> Prompt(Op.CreateSite, "Create site")
    Area.Meetings -> Prompt(Op.CreateMeeting, "New meeting")
    Area.Letters -> Prompt(Op.DraftMail, "Write a draft", id)
    else -> null
}

@Composable fun DriveChoices(m: WorkspaceModel) {
    val p = m.page
    val file = m.moving
    if (file != null) {
        Panel(Modifier.fillMaxWidth()) {
            Text("Choose a folder for " + file.title)
            if ((p.id == null || p.writable) && p.id != file.id && p.query.isBlank() && p.filter == FileFilter.All) {
                Action("Move here", !m.busy) {
                    m.action(Prompt(Op.UpdateFile, "Move file?", file.id, "move", "Move " + file.title + " to " + p.name + "? People with access may change.", value = p.id.orEmpty()))
                }
            }
            TextButton({ m.moving = null }) { Text("Cancel move") }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FileFilter.entries.forEach { f ->
            if (file == null || f == FileFilter.All) {
                FilterChip(
                    p.filter == f && p.id == null,
                    { m.go(Page(Area.Drive, filter = f, name = f.label)) },
                    { Text(f.label) }
                )
            }
        }
        if (Op.Drives in m.ops && file == null)OutlinedButton({ m.go(Page(Area.Drives)) }) { Text("Shared drives") }
    }
}

@Composable fun MoreActions(m: WorkspaceModel, row: Item) {
    val p = m.page
    val ops = m.ops

    @Composable fun option(label: String, x: Prompt) {
        if (x.op in ops)OutlinedButton({ m.action(x) }, enabled = !m.busy) { Text(label) }
    }
    when (p.area) {
        Area.Linked, Area.Home, Area.Drive -> {
            if (p.filter == FileFilter.Trash) {
                if (row.editable)option("Restore", Prompt(Op.Restore, "Restore file?", row.id, confirm = row.title))
                return
            }
            if (row.editable) {
                option("Rename", Prompt(Op.UpdateFile, "Rename", row.id, value = row.title))
                if (Op.UpdateFile in ops && row.type != "project") {
                    OutlinedButton({
                        m.moving = row
                        m.go(Page(Area.Drive, name = "My Drive"))
                    }) { Text("Move…") }
                }
            }
            val starred = p.filter == FileFilter.Starred
            val label = if (starred)"Remove star" else "Add star"
            option(label, Prompt(Op.UpdateFile, label, row.id, if (starred)"unstar" else "star", row.title))
            if (row.type !in listOf("folder", "project")) {
                option("Make a copy", Prompt(Op.Copy, "Copy as", row.id, value = "Copy of " + row.title))
                if (Op.Versions in ops)OutlinedButton({ m.go(Page(Area.Versions, row.id)) }) { Text("Version history") }
            }
            if (row.editable)option("Move to Trash", Prompt(Op.Trash, "Move to Trash?", row.id, confirm = row.title))
        }
        Area.Tasks -> row.task?.let { task ->
            if (row.editable && row.version != null) {
                if (row.type == "pending") {
                    option("Accept task", Prompt(Op.AcceptTask, "Accept this task?", row.id, confirm = row.title, version = row.version))
                    option("Decline task", Prompt(Op.DeclineTask, "Decline this task?", row.id, confirm = row.title))
                }
                option("Edit task", Prompt(Op.UpdateTask, "Edit task", row.id, "edit", value = row.title, secondary = row.body.orEmpty(), version = row.version))
                if (row.type == "open" && task.parent == null) {
                    option("Add subtask", Prompt(Op.AddTask, "Add subtask", task.list, row.id))
                }
                val star = if (task.starred) "Remove star" else "Add star"
                option(star, Prompt(Op.UpdateTask, star, row.id, if (task.starred) "unstar" else "star", row.title, version = row.version))
                option("Set due date", Prompt(Op.UpdateTask, "Set an all-day due date", row.id, "due", value = task.due.orEmpty(), version = row.version))
                if (task.due != null) option("Clear due date", Prompt(Op.UpdateTask, "Clear due date?", row.id, "clearDue", row.title, version = row.version))
                if (task.manage && task.steps == 0)
                    option("Delete task", Prompt(Op.DeleteTask, "Delete this task permanently?", row.id, confirm = row.title))
            }
        }
        Area.Projects -> if (Op.Progress in ops)OutlinedButton({ m.go(Page(Area.Progress, row.id)) }) { Text("Progress updates") }
        Area.Access -> if (p.writable && row.body != null)option("Remove access", Prompt(Op.Revoke, "Remove access?", p.id, row.type, "Remove " + row.title + " from " + p.extra + "?", row.body))
        Area.Thread -> {
            option("Mark read", Prompt(Op.MarkMail, "Mark read?", p.extra, "seen", row.title, row.id))
            option("Mark unread", Prompt(Op.MarkMail, "Mark unread?", p.extra, "unseen", row.title, row.id))
        }
        Area.Messages -> if (row.type == "message") {
            if (p.extra == null)OutlinedButton({ m.go(p.copy(name = "Thread", extra = row.thread ?: row.id, query = "")) }) { Text("Open thread") }
            option("Read up to here", Prompt(Op.Seen, "Mark as read?", p.id, row.thread ?: p.extra, "Mark this and earlier messages as read.", row.id))
            if (p.writable && Op.Reaction in ops) {
                Text("Reactions")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf("👍", "❤️", "🎉", "👀", "✅") + row.mine).distinct().forEach { emoji ->
                        val mine = emoji in row.mine
                        val op = if (mine)Op.RemoveReaction else Op.Reaction
                        if (op in ops)FilterChip(mine, { m.action(Prompt(op, if (mine)"Remove reaction?" else "Add reaction?", p.id, row.id, emoji + " · " + row.title, emoji)) }, { Text(emoji) })
                    }
                }
            }
        }
        else -> Unit
    }
}
