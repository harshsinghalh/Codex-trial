// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.cachedDraft
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val viewSaver = Saver<IssueView, String>({ it.encode().toString() }, { JSONObject(it).readView() })

@Composable
internal fun ViewControls(
    active: IssueView,
    catalog: Catalog,
    columns: PersistentList<Lane>,
    tickets: PersistentList<Ticket>,
    client: Collaboration,
    apply: (IssueView) -> Unit,
) {
    val work = rememberOperations()
    val empty = remember(client, catalog.project.id) { SavedViews(client.account, catalog.project.id) }
    var saved by remember(empty) { mutableStateOf<SavedViews?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(client, empty) {
        client
            .cachedDraft(empty.key)
            .map(empty::load)
            .catch {
                saved = null
                work.failed("Saved views could not be read. Existing views are protected.")
            }.collect { saved = it }
    }
    val name = saved?.entries?.find { it.view == active }?.name
    val label = name ?: if (active == IssueView()) "Views" else "Custom view"
    TextButton(onClick = { editing = true }, modifier = Modifier.widthIn(max = 144.dp)) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (editing) {
        val directory =
            if (active.group == Grouping.Assignee) {
                catalog
            } else {
                catalog.withPeople(tickets, active.assignee, client, work)
            }
        ViewDialog(active, directory, columns, saved, work, { editing = false }, apply) { next, view ->
            val previous = saved
            work.run("Saved views changed or storage is unavailable. Reopen the project to retry.") {
                check(empty.load(client.data.draft(empty.key)) == previous)
                client.data.save(empty.key, next.encode())
                saved = next
                if (view != null) {
                    editing = false
                    apply(view)
                }
            }
        }
    }
}

@Composable
internal fun ViewDialog(
    active: IssueView,
    catalog: Catalog,
    columns: PersistentList<Lane>,
    saved: SavedViews?,
    work: Operations,
    close: () -> Unit,
    apply: (IssueView) -> Unit,
    persist: (SavedViews, IssueView?) -> Unit,
) {
    var draft by rememberSaveable(stateSaver = viewSaver) { mutableStateOf(active) }
    var name by rememberSaveable { mutableStateOf("") }
    val idle = !work.busy
    AlertDialog(
        onDismissRequest = { if (idle) close() },
        title = { Text("Issue views") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                work.Feedback()
                if (saved != null && saved.entries.isNotEmpty()) {
                    val choices = Options(saved.entries.map { Choice(it.name, it.name) }.toPersistentList())
                    PickField("Saved views", choices, saved.find(name)?.name, idle) { key ->
                        val selected = saved.find(requireNotNull(key))
                        if (selected != null) {
                            name = selected.name
                            draft = selected.view
                        }
                    }
                }
                ViewOptions(draft, catalog, columns, idle) { draft = it }
                TextButton(enabled = idle, onClick = {
                    draft = IssueView()
                    name = ""
                }) {
                    Text("Reset filters and layout")
                }
                if (saved != null) ViewName(saved, name, { name = it }, draft, idle, persist)
            }
        },
        confirmButton = {
            TextButton(enabled = idle, onClick = {
                close()
                apply(draft)
            }) { Text("Apply") }
        },
        dismissButton = { TextButton(enabled = idle, onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun ViewName(
    saved: SavedViews,
    name: String,
    rename: (String) -> Unit,
    draft: IssueView,
    idle: Boolean,
    persist: (SavedViews, IssueView?) -> Unit,
) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    val original = saved.find(name)
    Text("Saved on this device for this account and project")
    OutlinedTextField(name, rename, label = { Text("View name") }, singleLine = true, enabled = idle)
    val valid = name.trim().length in 1..MAX_VIEW_NAME && name.none(Char::isISOControl)
    val room = original != null || saved.entries.size < MAX_VIEWS
    if (!room) Text("Delete a saved view to make room.")
    TextButton(enabled = idle && valid && room, onClick = { persist(saved.save(name, draft, original), draft) }) {
        Text(if (original == null) "Save and apply" else "Replace and apply")
    }
    if (original != null) {
        TextButton(enabled = idle, onClick = { confirm = true }) { Text("Delete saved view") }
        if (confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text("Delete “" + original.name + "”?") },
                confirmButton = {
                    TextButton(onClick = {
                        confirm = false
                        persist(saved.delete(original), null)
                    }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
            )
        }
    }
}

internal fun priorityOptions() =
    Options(
        Priority.entries
            .map {
                Choice(it.ordinal.toString(), it.name)
            }.toPersistentList(),
    )

private fun Options.anyValue() = copy(items = items.add(0, Choice(null, "Any")))

@Composable
private fun ViewOptions(
    view: IssueView,
    catalog: Catalog,
    columns: PersistentList<Lane>,
    enabled: Boolean,
    update: (IssueView) -> Unit,
) {
    val groups = Options(Grouping.entries.map { Choice(it.name, it.name) }.toPersistentList())
    val order = Options(Ordering.entries.map { Choice(it.name, it.label) }.toPersistentList())
    val statuses = Options(columns.map { Choice(it.id, it.title) }.toPersistentList())
    PickField("Group by", groups, view.group.name, enabled) {
        update(view.copy(group = Grouping.valueOf(requireNotNull(it))))
    }
    PickField("Sort by", order, view.order.name, enabled) {
        update(view.copy(order = Ordering.valueOf(requireNotNull(it))))
    }
    PickField("Status", statuses.anyValue(), view.status, enabled) { update(view.copy(status = it)) }
    PickField("Priority", priorityOptions().anyValue(), view.priority?.toString(), enabled) {
        update(view.copy(priority = it?.toInt()))
    }
    PickField("Assignee", catalog.people.withEmpty(true), view.assignee, enabled) {
        update(view.copy(assignee = it))
    }
    PickField("Component", catalog.components.withEmpty(true), view.component, enabled) {
        update(view.copy(component = it))
    }
    PickField("Milestone", catalog.milestones.withEmpty(true), view.milestone, enabled) {
        update(view.copy(milestone = it))
    }
}
