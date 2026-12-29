// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.patch
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONObject

@Composable
internal fun IssueList(
    window: IssueWindow,
    change: (IssueWindow) -> Unit,
    columns: PersistentList<Lane>,
    base: PersistentList<Ticket>,
    catalog: Catalog,
    kinds: PersistentList<Record>,
    client: Collaboration,
    choose: (String) -> Unit,
) {
    val view = window.view
    val work = rememberOperations()
    val request = remember(window) { window.listQuery() }
    val tickets =
        if (request == null) {
            base
        } else {
            val matches = work.rows(request.parameters(), "Could not load this view") { client.watch(request) }
            if (matches.size > window.filteredCount) {
                TextButton(onClick = { change(window.moreMatches()) }) { Text("Load more matches") }
            }
            remember(matches, window) {
                matches
                    .take(
                        window.filteredCount,
                    ).map { it.ticket() }
                    .filter { it.project == window.project }
                    .toPersistentList()
            }
        }
    val directory =
        if (view.group == Grouping.Assignee) {
            catalog.withPeople(tickets, view.assignee, client, work)
        } else {
            catalog
        }
    work.Feedback()
    var search by rememberSaveable(view) { mutableStateOf("") }
    Row {
        OutlinedTextField(
            search,
            { search = it },
            Modifier.weight(1f),
            singleLine = true,
            label = { Text("Find in loaded issues") },
        )
        ViewControls(view, directory, columns, tickets, client) { change(window.show(it)) }
    }
    val visible =
        remember(view, tickets, columns, directory, search) {
            view.grouped(tickets, columns, directory, search)
        }
    key(view, search) { SelectableList(visible, catalog, kinds, columns, client, choose) }
}

@Composable
private fun SelectableList(
    visible: PersistentList<Lane>,
    catalog: Catalog,
    kinds: PersistentList<Record>,
    columns: PersistentList<Lane>,
    client: Collaboration,
    choose: (String) -> Unit,
) {
    var selected by remember { mutableStateOf(persistentMapOf<String, Record>()) }
    var pending by remember { mutableStateOf<Ticket?>(null) }
    val clear: () -> Unit = { selected = persistentMapOf() }
    BackHandler(enabled = selected.isNotEmpty(), onBack = clear)
    if (selected.isNotEmpty()) {
        SelectionActions(visible.resolveSelection(selected), clear) { work, rows ->
            BulkEdit(client, rows, catalog, work, clear)
        }
    }
    val editor = rememberOperations()
    pending?.let { ticket ->
        val current = visible.findTicket(ticket.source.id)?.takeIf { catalog.writable }
        val allowed = triageOptions(kinds, columns, ticket.kind)
        TriageDialog(ticket, current, allowed, editor, { pending = null }) { edit ->
            editor.run("Could not update this issue") {
                client.data.write(edit)
                pending = null
            }
        }
    }
    if (visible.isEmpty()) Text("No matching issues.", Modifier.padding(vertical = 16.dp))
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        visible.forEach { lane ->
            item(key = "group." + lane.id, contentType = "group") {
                Text(lane.title + " · " + lane.cards.size, style = MaterialTheme.typography.titleMedium)
            }
            items(lane.cards, key = { "issue." + it.source.id }, contentType = { "issue" }) { card ->
                val id = card.source.id
                val toggle: () -> Unit = {
                    selected = if (id in selected) selected.remove(id) else selected.put(id, card.source)
                }
                TriageRow(
                    card,
                    id in selected,
                    selected.isEmpty() && catalog.writable,
                    toggle,
                    { if (selected.isEmpty()) choose(id) else toggle() },
                    { pending = card },
                )
            }
        }
    }
}

internal fun List<Lane>.resolveSelection(selected: PersistentMap<String, Record>): PersistentList<Record>? {
    val rows = flatMap { it.cards }.map { it.source }.filter { it.id in selected }
    return rows.takeIf { it.size == selected.size && it.all { row -> selected[row.id] == row } }?.toPersistentList()
}

// Keep the operation alive if optimistic changes remove the rows from the active filter.
@Composable
internal fun SelectionActions(
    rows: PersistentList<Record>?,
    clear: () -> Unit,
    actions: @Composable (Operations, PersistentList<Record>) -> Unit,
) {
    val work = rememberOperations()
    work.Feedback()
    if (rows != null) {
        actions(work, rows)
    } else if (!work.busy) {
        TextButton(onClick = clear) { Text("Selection changed · Clear") }
    }
}

@Composable
private fun BulkEdit(
    client: Collaboration,
    selection: PersistentList<Record>,
    catalog: Catalog,
    work: Operations,
    clear: () -> Unit,
) {
    Assignments(selection, catalog, work, client, clear)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(enabled = !work.busy, onClick = clear) { Text("Clear (" + selection.size + ")") }
        Priority.entries.forEach { p ->
            TextButton(enabled = !work.busy && catalog.writable, onClick = {
                work.run("Could not apply the selected priority") {
                    client.commit(selection.map { it.patch(JSONObject().put("priority", p.ordinal)) })
                    clear()
                }
            }) { Text(p.name) }
        }
    }
}
