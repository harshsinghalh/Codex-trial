// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.nativebridge.between
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

@Composable
internal fun CreateIssue(
    client: Collaboration,
    project: Record?,
    kinds: PersistentList<Record>,
    statuses: PersistentList<Record>,
    tickets: PersistentList<Ticket>,
    parent: Record?,
    dismiss: () -> Unit,
    choose: (String) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var priority by remember { mutableStateOf(Priority.None) }
    val work = rememberOperations()
    val allowed = kinds.filter { it.attr("kind") != if (parent == null) "subtask" else "task" }
    var kindId by remember { mutableStateOf("") }
    val kind = allowed.find { it.id == kindId } ?: allowed.firstOrNull()
    val choices = kind?.statuses().orEmpty()
    var selected by remember(kind, project) { mutableStateOf(project?.attr("defaultIssueStatus").orEmpty()) }
    val status = selected.takeIf { it in choices } ?: choices.firstOrNull()
    val catalog = project?.let { projectCatalog(it, client, work) }
    var refs by remember(project?.id) { mutableStateOf(InitialReferences()) }
    val enabled = !work.busy && refs.canSubmit(catalog, title, kind, status)
    AlertDialog(
        onDismissRequest = {
            if (!work.busy) dismiss()
        },
        title = { Text(if (parent == null) "New issue" else "Add sub-issue") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(project?.title ?: "Choose a project first")
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, enabled = !work.busy)
                if (allowed.isEmpty()) Text("No compatible issue type is available.")
                ProjectChoices(allowed.toPersistentList(), kind?.id) { kindId = it }
                val states = choices.mapNotNull { key -> statuses.find { it.id == key } }
                ProjectChoices(states.toPersistentList(), status) { selected = it }
                PriorityOptions(priority) { priority = it }
                if (catalog != null) {
                    ReferenceChoices(catalog, refs, !work.busy) { refs = it }
                }
                work.Feedback()
            }
        },
        confirmButton = {
            TextButton(enabled = enabled, onClick = {
                work.run("Could not create issue. An active server connection is required.") {
                    val space = requireNotNull(project)
                    check(refs.valid(requireNotNull(catalog)))
                    val state = requireNotNull(status)
                    val draft = NewIssue(space, requireNotNull(kind), title, state, parent, priority, refs)
                    val change = draft.reserve(firstRank(tickets, state), client::issueNumber)
                    client.data.write(change)
                    dismiss()
                    choose(change.id)
                }
            }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !work.busy) { Text("Cancel") } },
    )
}

@Composable
internal fun ProjectChoices(
    options: PersistentList<Record>,
    selected: String?,
    select: (String) -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { entry ->
            FilterChip(selected == entry.id, { select(entry.id) }, { Text(entry.title) })
        }
    }
}

@Composable
private fun PriorityOptions(
    priority: Priority,
    choose: (Priority) -> Unit,
) {
    Text("Priority")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Priority.entries.forEach { option ->
            FilterChip(selected = option == priority, onClick = { choose(option) }, label = { Text(option.name) })
        }
    }
}

private fun firstRank(
    tickets: List<Ticket>,
    state: String,
): String {
    val first =
        tickets
            .asSequence()
            .filter { it.status == state }
            .map { it.rank }
            .filter(
                String::isNotEmpty,
            ).minOrNull()
    return between(null, first)
}

@Composable
internal fun ReferenceChoices(
    catalog: Catalog,
    refs: InitialReferences,
    idle: Boolean,
    update: (InitialReferences) -> Unit,
) {
    val enabled = idle && catalog.writable
    PickField("Component", catalog.components.withEmpty(false), refs.component, enabled) {
        update(refs.copy(component = requireNotNull(it)))
    }
    PickField("Milestone", catalog.milestones.withEmpty(false), refs.milestone, enabled) {
        update(refs.copy(milestone = requireNotNull(it)))
    }
}

private fun InitialReferences.canSubmit(
    catalog: Catalog?,
    title: String,
    kind: Record?,
    status: String?,
): Boolean = catalog != null && valid(catalog) && title.isNotBlank() && kind != null && status != null
