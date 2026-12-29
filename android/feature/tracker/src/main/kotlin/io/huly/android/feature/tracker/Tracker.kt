// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.match
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

@Composable
fun Tracker(
    rows: PersistentList<Record>,
    window: IssueWindow,
    change: (IssueWindow) -> Unit,
    client: Collaboration,
    create: Boolean,
    finishCreate: () -> Unit,
    choose: (String) -> Unit,
) {
    val work = rememberOperations()
    val projects = window.projects(work, client)
    val statuses = work.rows(STATUS, "Could not load statuses") { client.watch(Query(STATUS)) }
    val types = work.rows(KIND, "Could not load issue types") { client.watch(Query(KIND)) }
    val board = window.board
    var adding by remember { mutableStateOf(false) }
    val project = projects.active
    val current = project?.id ?: window.project.ifEmpty { rows.firstOrNull()?.attr("space") }
    LaunchedEffect(current) {
        if (current != null && current != window.project) change(IssueWindow(current, board = board))
    }
    val kinds = remember(types, project) { issueKinds(types, project) }
    val tickets = remember(rows, current, window) { window.tickets(rows, current) }
    val columns = remember(tickets, statuses, kinds) { lanes(tickets, statuses, kinds) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row {
            Text("Issues", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { change(window.copy(board = !board)) }) { Text(if (board) "List" else "Board") }
            TextButton(onClick = { adding = true }) { Text("New") }
        }
        ProjectRow(projects, current) { if (it != window.project) change(IssueWindow(it, board = board)) }
        val more = rows.size > window.count
        if (more &&
            window.listQuery() == null
        ) {
            TextButton(onClick = { change(window.next()) }) { Text("Load more issues") }
        }
        work.Feedback()
        if (board) {
            IssueBoard(columns, kinds, more, work, client, choose)
        } else if (project != null && project.id == window.project) {
            key(client, project.id) {
                val catalog = projectCatalog(project, client, work)
                IssueList(window, change, columns, tickets, catalog, kinds, client, choose)
            }
        }
    }
    if (adding || create) {
        CreateIssue(client, project, kinds, statuses, tickets, null, {
            adding = false
            finishCreate()
        }, choose)
    }
}

@Composable
private fun IssueBoard(
    columns: PersistentList<Lane>,
    kinds: PersistentList<Record>,
    more: Boolean,
    work: Operations,
    client: Collaboration,
    choose: (String) -> Unit,
) {
    Kanban(columns, choose) { card, where ->
        if (more && where.before == null) {
            work.failed("Load the remaining issues before moving to the end.")
            return@Kanban
        }
        work.run("Move failed. Check the issue type and current order.") {
            val lane = columns.first { it.id == where.lane }
            val allowed = kinds.firstOrNull { it.id == card.kind }?.statuses().orEmpty()
            require(card.status == lane.id || lane.id in allowed)
            val edits = moveCards(card, lane, where.before)
            if (edits.size == 1) client.data.write(edits.single()) else client.commit(edits)
        }
    }
}

private const val PROJECT_PAGE = 100

private data class Projects(
    val rows: PersistentList<Record>,
    val active: Record?,
    val more: (() -> Unit)?,
)

@Composable
private fun IssueWindow.projects(
    work: Operations,
    client: Collaboration,
): Projects {
    var limit by rememberSaveable { mutableIntStateOf(PROJECT_PAGE) }
    val rows =
        work.rows("projects.$limit", "Could not load projects") {
            client.watch(Query(PROJECT, options = """{"sort":{"_id":1},"limit":${limit + 1}}"""))
        }
    val page = remember(rows, limit) { rows.take(limit).toPersistentList() }
    val selected = selected(page)
    val extra =
        if (project.isNotEmpty() && selected == null) {
            work
                .rows("project.$project", "Could not load the selected project") {
                    client.watch(match(PROJECT, "_id", project))
                }.firstOrNull { it.id == project }
        } else {
            null
        }
    return Projects(
        if (extra != null) page.add(0, extra) else page,
        selected ?: extra,
        if (rows.size > limit) ({ limit += PROJECT_PAGE }) else null,
    )
}

@Composable
private fun ProjectRow(
    projects: Projects,
    selected: String?,
    choose: (String) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(projects.rows, key = { "project." + it.id }, contentType = { "project" }) { item ->
            FilterChip(item.id == selected, { choose(item.id) }, { Text(item.title) })
        }
        projects.more?.let { more ->
            item(key = "more", contentType = "more") { TextButton(onClick = more) { Text("Load more projects") } }
        }
    }
}

private fun issueKinds(
    types: List<Record>,
    project: Record?,
): PersistentList<Record> {
    val parent = project?.attr("type")
    return types.filter { it.attr("parent") == parent && it.attr("ofClass") == ISSUE }.toPersistentList()
}

private fun IssueWindow.tickets(
    rows: List<Record>,
    current: String?,
): PersistentList<Ticket> =
    rows
        .take(count)
        .map { it.ticket() }
        .filter { it.project == current }
        .toPersistentList()

private fun IssueWindow.selected(projects: List<Record>): Record? =
    if (project.isEmpty()) projects.firstOrNull() else projects.find { it.id == project }
