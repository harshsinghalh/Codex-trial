// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import android.app.DatePickerDialog
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.match
import io.huly.android.core.enginebridge.membership
import io.huly.android.feature.chunter.messageText
import kotlinx.collections.immutable.PersistentList
import kotlinx.coroutines.flow.catch
import java.time.LocalDate

private const val PAGE = 200

@Composable
fun PeopleOperations(
    client: Collaboration,
    open: (Query) -> Unit,
) {
    var chart by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!chart, { chart = false }, { Text("Time off") })
            FilterChip(chart, { chart = true }, { Text("Departments") })
        }
        if (chart) Departments(client, open) else Requests(client, open)
    }
}

@Composable
private fun Requests(
    client: Collaboration,
    open: (Query) -> Unit,
) {
    val work = rememberOperations()
    val members = remember(client) { client.membership().catch { work.failed("Could not check access") } }
    val user by members.collectAsStateWithLifecycle(null)
    val people =
        work.rows("employee", "Could not load your staff record") {
            client.watch(match(PERSON, "personUuid", client.account))
        }
    val staff = people.singleOrNull()
    val types = work.rows("types", "Could not load request types") { client.watch(Query(REQUEST_TYPE)) }
    var create by remember { mutableStateOf(false) }
    var mine by rememberSaveable { mutableStateOf(true) }
    val enabled =
        staff != null && staff.department().isNotBlank() && staff.employee(client.account)?.active == true &&
            user?.readOnly == false && types.isNotEmpty()
    Row {
        TextButton(onClick = { create = true }, enabled = enabled) { Text("Request time off") }
        TextButton(onClick = { mine = !mine }) { Text(if (mine) "Show team" else "Show mine") }
    }
    if (!enabled) Text("New requests need an active staff profile, a request type and write access.")
    if (create && staff != null) {
        LeaveForm(staff, types, enabled, work, { create = false }) { draft ->
            work.run("Could not submit. Check your staff profile, access and any overlapping requests.") {
                client.requestLeave(requireNotNull(user), draft)
                create = false
            }
        }
    } else {
        work.Feedback()
    }
    if (!mine || staff != null) RequestList(client, types, if (mine) staff?.id else null, work, open)
}

@Composable
private fun RequestList(
    client: Collaboration,
    types: PersistentList<Record>,
    person: String?,
    work: Operations,
    open: (Query) -> Unit,
) {
    var limit by remember(person) { mutableIntStateOf(PAGE) }
    val rows =
        work.rows("requests.$person.$limit", "Could not load time off") {
            val request = if (person != null) match(REQUEST, "attachedTo", person) else Query(REQUEST)
            client.watch(request.copy(options = """{"sort":{"modifiedOn":-1},"limit":$limit}"""))
        }
    val request = remember(rows) { linkedQuery(PERSON, rows.map { it.attr("attachedTo") }) }
    val people =
        if (request == null) {
            null
        } else {
            work.rows(request.filter, "Could not load staff names") {
                client.watch(request)
            }
        }
    val names = remember(people) { people.orEmpty().associate { it.id to it.displayName() } }
    val labels = remember(types) { types.associate { it.id to it.title.substringAfterLast(':') } }
    if (rows.isEmpty()) Text("No requests loaded.")
    LazyColumn {
        items(rows, key = { it.id }) { row ->
            val label = labels[row.attr("type")] ?: row.attr("type").substringAfterLast(':')
            val dates = remember(row) { runCatching { row.leaveDates().label() }.getOrDefault("Check dates") }
            TextButton(onClick = { open(match(REQUEST, "_id", row.id)) }) {
                Column(Modifier.fillMaxWidth()) {
                    Text((names[row.attr("attachedTo")] ?: "Staff") + " · " + label)
                    Text(dates, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (rows.size == limit) item { TextButton(onClick = { limit += PAGE }) { Text("More requests") } }
    }
}

@Composable
fun TimeOffDetails(
    item: Record,
    open: (Query) -> Unit,
) {
    if (item.type != REQUEST) return
    Text(item.attr("type").substringAfterLast(':'), style = MaterialTheme.typography.titleMedium)
    Text(remember(item) { runCatching { item.leaveDates().label() }.getOrDefault("Check dates") })
    Text(messageText(item.attr("description")))
    item.attr("attachedTo").takeIf { it.isNotBlank() }?.let {
        TextButton(onClick = { open(match(PERSON, "_id", it)) }) { Text("Staff profile") }
    }
}

@Composable
internal fun LeaveForm(
    staff: Record,
    types: PersistentList<Record>,
    enabled: Boolean,
    work: Operations,
    close: () -> Unit,
    submit: (LeaveDraft) -> Unit,
) {
    var first by remember { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var last by remember { mutableLongStateOf(first) }
    var description by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<String?>(null) }
    val selected = types.find { it.id == chosen }
    AlertDialog(
        onDismissRequest = { if (!work.busy) close() },
        title = { Text("Request time off") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                work.Feedback()
                Text(staff.displayName())
                Text("Choose a request type")
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    types.forEach { type ->
                        FilterChip(type == selected, { chosen = type.id }, { Text(type.title.substringAfterLast(':')) })
                    }
                }
                LeaveDay("From", first) {
                    first = it
                    last = maxOf(first, last)
                }
                LeaveDay("Through", last) { last = it }
                if (last < first) Text("Choose an end date on or after the start.")
                OutlinedTextField(description, { description = it }, label = { Text("Description") }, maxLines = 5)
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !work.busy) { Text("Cancel") } },
        confirmButton = {
            Button(
                onClick = { selected?.let { submit(LeaveDraft(staff, it, LeaveDates(first, last), description)) } },
                enabled = enabled && selected != null && first <= last && !work.busy,
            ) { Text("Submit request") }
        },
    )
}

@Composable
private fun LeaveDay(
    label: String,
    day: Long,
    choose: (Long) -> Unit,
) {
    val context = LocalContext.current
    val date = LocalDate.ofEpochDay(day)
    TextButton(onClick = {
        DatePickerDialog(
            context,
            { _, y, m, d -> choose(LocalDate.of(y, m + 1, d).toEpochDay()) },
            date.year,
            date.monthValue - 1,
            date.dayOfMonth,
        ).show()
    }) { Text("$label · $date") }
}

@Composable
private fun Departments(
    client: Collaboration,
    open: (Query) -> Unit,
) {
    val work = rememberOperations()
    var limit by remember { mutableIntStateOf(PAGE) }
    val groups =
        work.rows("departments.$limit", "Could not load departments") {
            client.watch(Query(DEPARTMENT, options = """{"sort":{"_id":1},"limit":$limit}"""))
        }
    val people =
        work.rows("staff.$limit", "Could not load staff") {
            client.watch(Query(STAFF, options = """{"sort":{"_id":1},"limit":$limit}"""))
        }
    val nodes = remember(groups, people) { organizationChart(groups, people) }
    val members = remember(client) { client.membership().catch { work.failed("Could not check access") } }
    val user by members.collectAsStateWithLifecycle(null)
    val grant =
        remember(people, groups, user) {
            people
                .singleOrNull { it.attr("personUuid") == user?.account && user?.readOnly == false }
                ?.let { authority(it, groups) }
        }
    var filing by remember(client) { mutableStateOf<String?>(null) }
    val target = people.find { it.id == filing }
    if (target != null && grant?.permits(target, client.account) == true) {
        key(target.id) { DelegateForm(client, target, work) { filing = null } }
    } else {
        work.Feedback()
    }
    if (people.size == limit || groups.size == limit) {
        TextButton(onClick = { limit += PAGE }) { Text("Load more departments and staff") }
    }
    if (nodes.isEmpty()) Text("No departments loaded.")
    LazyColumn {
        items(nodes, key = { it.department.id }) { node ->
            DepartmentRow(node, grant, { filing = it.id }, open)
        }
    }
}

@Composable
private fun DelegateForm(
    client: Collaboration,
    staff: Record,
    work: Operations,
    close: () -> Unit,
) {
    val members = remember(client) { client.membership().catch { work.failed("Could not check access") } }
    val user by members.collectAsStateWithLifecycle(null)
    val types = work.rows("delegate.types", "Could not load request types") { client.watch(Query(REQUEST_TYPE)) }
    LeaveForm(staff, types, user?.readOnly == false, work, close) { draft ->
        work.run("Could not file for this person. Check connection, dates and department access.") {
            client.fileForStaff(requireNotNull(user), draft)
            close()
        }
    }
}

@Composable
internal fun DepartmentRow(
    node: DepartmentNode,
    grant: LeaveAuthority? = null,
    file: ((Record) -> Unit)? = null,
    open: (Query) -> Unit,
) {
    var expanded by remember(node.department.id) { mutableStateOf(false) }
    val dept = node.department
    Column(Modifier.padding(start = (node.depth.coerceAtMost(5) * 12).dp)) {
        TextButton(onClick = { expanded = !expanded }) {
            Text(dept.title + " · " + node.people.size + if (expanded) " · Collapse" else " · Expand")
        }
        if (expanded) {
            TextButton(onClick = { open(match(DEPARTMENT, "_id", dept.id)) }) { Text("Department details") }
            node.people.forEach { person ->
                TextButton(onClick = { open(match(PERSON, "_id", person.id)) }) {
                    Text(person.displayName() + " · " + dept.teamRole(person.id))
                }
                if (file != null && grant != null && grant.permits(person, grant.manager.attr("personUuid"))) {
                    TextButton(onClick = { file(person) }) { Text("Request time off for " + person.displayName()) }
                }
            }
        }
    }
}
