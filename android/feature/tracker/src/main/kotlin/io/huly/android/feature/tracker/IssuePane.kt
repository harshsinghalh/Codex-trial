// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.editor.DocumentEditor
import io.huly.android.core.editor.DocumentImage
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.EditorAction
import io.huly.android.core.enginebridge.EditorFrame
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.match
import io.huly.android.core.enginebridge.patch
import io.huly.android.core.enginebridge.timeReport
import io.huly.android.feature.chunter.Conversation
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONObject

@Composable
fun IssuePane(
    record: Record,
    issues: PersistentList<Record>,
    client: Collaboration,
    frame: EditorFrame,
    submit: (EditorAction) -> Unit,
    choose: (String?) -> Unit,
    openRelated: (Query) -> Unit,
    timer: () -> Unit,
) {
    var mode by remember(record.id) { mutableStateOf("Details") }
    val details = { mode = "Details" }
    BackHandler(enabled = mode != "Details", onBack = details)
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick = { choose(null) }) { Text("Back") }
            TextButton(onClick = timer) { Text("Timer") }
            listOf("Details", "Description", "Comments").forEach { page ->
                FilterChip(mode == page, { mode = page }, { Text(page) })
            }
        }
        when (mode) {
            "Comments" -> Conversation(record, client, details)
            "Description" ->
                DocumentEditor(
                    record.title,
                    frame.takeIf { it.document == record.id } ?: EditorFrame(record.id),
                    submit,
                    openRelated,
                    { file, label -> DocumentImage(file, label, client.data) },
                    client::watch,
                    media = client.data,
                ) { Text(record.attr("identifier")) }
            else -> IssueFields(record, issues, client, choose)
        }
    }
}

@Composable
private fun IssueFields(
    record: Record,
    issues: PersistentList<Record>,
    client: Collaboration,
    choose: (String?) -> Unit,
) {
    val work = rememberOperations()
    val ticket = remember(record) { record.ticket() }
    val status = work.rows(STATUS, "Could not load statuses") { client.watch(Query(STATUS)) }
    val kinds = work.rows(KIND, "Could not load types") { client.watch(Query(KIND)) }
    val projects =
        work.rows("project." + ticket.project, "Could not load project") {
            client.watch(match(PROJECT, "_id", ticket.project))
        }
    val project = projects.find { it.id == ticket.project }
    val kind = kinds.find { it.id == ticket.kind }
    val options =
        kind
            ?.statuses()
            .orEmpty()
            .mapNotNull { id -> status.find { it.id == id } }
            .toPersistentList()
    var add by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(ticket.identifier, style = MaterialTheme.typography.labelLarge)
        work.Feedback()
        EditTitle(record, work, client)
        Text("Status", style = MaterialTheme.typography.titleMedium)
        if (options.isEmpty()) Text(status.find { it.id == ticket.status }?.title ?: ticket.status)
        ProjectChoices(options, ticket.status) { id ->
            work.run("Could not change status") { client.data.write(record.patch(JSONObject().put("status", id))) }
        }
        PriorityChoices(ticket, client, work)
        if (project != null) {
            key(record.id) {
                Assignments(persistentListOf(record), projectCatalog(project, client, work), work, client)
            }
        }
        TimeFields(record, client, work)
        key(record.id) {
            IssueLinks(record, client, work, choose) { add = true }
        }
        References(record, work, client)
    }
    if (add) {
        val choices = kinds.filter { it.attr("parent") == project?.attr("type") && it.attr("ofClass") == ISSUE }
        val existing = issues.filter { it.attr("space") == ticket.project }.map { it.ticket() }.toPersistentList()
        CreateIssue(client, project, choices.toPersistentList(), status, existing, record, { add = false }, choose)
    }
}

@Composable
private fun PriorityChoices(
    ticket: Ticket,
    client: Collaboration,
    work: Operations,
) {
    Text("Priority", style = MaterialTheme.typography.titleMedium)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        Priority.entries.forEach { value ->
            FilterChip(ticket.priority == value.ordinal, {
                work.run("Could not update priority") {
                    client.data.write(ticket.source.patch(JSONObject().put("priority", value.ordinal)))
                }
            }, { Text(value.name) })
        }
    }
}

@Composable
private fun EditTitle(
    issue: Record,
    work: Operations,
    client: Collaboration,
) {
    var title by remember(issue.title, issue.id) { mutableStateOf(issue.title) }
    OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Issue title") })
    if (title != issue.title) {
        TextButton(enabled = title.isNotBlank() && !work.busy, onClick = {
            work.run(
                "Title could not be saved",
            ) { client.data.write(issue.patch(JSONObject().put("title", title.trim()))) }
        }) { Text("Save title") }
    }
}

@Composable
private fun TimeFields(
    issue: Record,
    client: Collaboration,
    work: Operations,
) {
    val info = JSONObject(issue.json)
    val estimation = info.optDouble("estimation", 0.0).toString()
    var estimate by remember(issue.id, estimation) { mutableStateOf(estimation) }
    var hours by remember(issue.id) { mutableStateOf("") }
    var note by remember(issue.id) { mutableStateOf("") }
    Text("Logged · " + info.optDouble("reportedTime", 0.0) + " h", style = MaterialTheme.typography.titleMedium)
    Row {
        OutlinedTextField(estimate, {
            estimate = it
        }, Modifier.weight(1f), label = { Text("Estimate (h) ") }, singleLine = true)
        TextButton(
            enabled =
                estimate != estimation && estimate.toDoubleOrNull()?.let {
                    it.isFinite() && it >= 0
                } == true,
            onClick = {
                work.run("Estimate could not be saved") {
                    client.data.write(issue.patch(JSONObject().put("estimation", estimate.toDouble())))
                }
            },
        ) { Text("Save") }
    }
    OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Work notes") })
    Row {
        OutlinedTextField(hours, { hours = it }, Modifier.weight(1f), label = { Text("Hours") }, singleLine = true)
        TextButton(enabled = !work.busy && hours.toDoubleOrNull()?.let { it.isFinite() && it > 0 } == true, onClick = {
            work.run("Time report could not be saved") {
                val employee =
                    client.data
                        .query(
                            match("contact:class:Person", "personUuid", client.account),
                        ).firstOrNull()
                client.data.write(issue.timeReport(hours.toDouble(), note, employee?.id))
                hours = ""
                note = ""
            }
        }) { Text("Log time") }
    }
}

@Composable
private fun References(
    issue: Record,
    work: Operations,
    client: Collaboration,
) {
    val tags =
        work.rows("tags." + issue.id, "Could not load labels") {
            client.watch(match("tags:class:TagReference", "attachedTo", issue.id))
        }
    val files =
        work.rows("files." + issue.id, "Could not load attachments") {
            client.watch(match("attachment:class:Attachment", "attachedTo", issue.id))
        }
    tags.forEach { Text("Label · " + it.title) }
    files.forEach { entry ->
        Text(entry.title)
        if (entry.attr("type").startsWith("image/")) DocumentImage(entry.attr("file"), entry.title, client.data)
    }
}
