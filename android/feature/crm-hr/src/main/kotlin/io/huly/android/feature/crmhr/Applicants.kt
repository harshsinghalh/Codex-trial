// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn

private const val PAGE = 100

@Composable
fun Applicants(
    client: Collaboration,
    open: (Query) -> Unit,
) {
    val work = rememberOperations()
    var limit by remember { mutableIntStateOf(PAGE) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val vacancies =
        work.rows("vacancies.$limit", "Could not load vacancies") {
            client.watch(Query(VACANCY, options = """{"sort":{"name":1},"limit":$limit}"""))
        }
    val selected =
        vacancies.find { it.id == chosen } ?: vacancies.firstOrNull { !it.archived() } ?: vacancies.firstOrNull()
    Column(Modifier.padding(horizontal = 12.dp)) {
        Text("Applicants", style = MaterialTheme.typography.titleLarge)
        work.Feedback()
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(vacancies, key = { it.id }) { vacancy ->
                FilterChip(vacancy == selected, { chosen = vacancy.id }, { Text(vacancy.title) })
            }
            if (vacancies.size == limit) {
                item { TextButton(onClick = { limit += PAGE }) { Text("More vacancies") } }
            }
        }
        if (selected ==
            null
        ) {
            Text("No vacancies loaded.")
        } else {
            key(selected.id) { Vacancy(selected, client, work, open) }
        }
    }
}

@Composable
private fun Vacancy(
    vacancy: Record,
    client: Collaboration,
    work: Operations,
    open: (Query) -> Unit,
) {
    var limit by remember { mutableIntStateOf(PAGE) }
    val members =
        remember(client) { client.membership().catch { work.failed("Could not check workspace permissions") } }
    val user by members.collectAsStateWithLifecycle(null)
    val enabled = user?.readOnly == false && !work.busy && !vacancy.archived()
    val rows =
        work.rows("applicants.$limit", "Could not load applications") {
            val options = """{"sort":{"rank":1,"_id":1},"limit":$limit}"""
            client.watch(match(APPLICANT, "space", vacancy.id).copy(options = options))
        }
    val types =
        work.rows("types." + vacancy.attr("type"), "Could not load the vacancy workflow") {
            client.watch(match(TYPE, "parent", vacancy.attr("type")))
        }
    val columns = rememberBoard(client, vacancy, rows, types, work)
    Row(Modifier.fillMaxWidth()) {
        TextButton(onClick = { open(match(VACANCY, "_id", vacancy.id)) }) {
            Text(if (vacancy.archived()) "Archived vacancy" else "View vacancy")
        }
        if (rows.size == limit) TextButton(onClick = { limit += PAGE }) { Text("More applicants") }
    }
    if (rows.isEmpty()) Text("No applications loaded for this vacancy.")
    ApplicantBoard(columns, enabled, { open(match(APPLICANT, "_id", it.id)) }) { application, status ->
        work.run("Move failed. Check the stage and your access, then retry.") {
            client.moveApplicant(requireNotNull(user), application, status)
        }
    }
}

@Composable
private fun rememberBoard(
    client: Collaboration,
    vacancy: Record,
    applicants: PersistentList<Record>,
    types: PersistentList<Record>,
    work: Operations,
): PersistentList<FunnelColumn> {
    val board =
        remember(client, vacancy, applicants, types) {
            val people = linkedQuery(PERSON, applicants.map { it.attr("attachedTo") })
            val stages = types.flatMap { it.stages(vacancy) } + applicants.map { it.attr("status") }
            val statuses = linkedQuery(STATUS, stages)
            val empty = flowOf(persistentListOf<Record>())
            combine(people?.let(client::watch) ?: empty, statuses?.let(client::watch) ?: empty) { candidates, states ->
                funnel(vacancy, applicants, types, states, candidates)
            }.flowOn(Dispatchers.Default).catch { work.failed("Could not load applicants and stages") }
        }
    val result by board.collectAsStateWithLifecycle(persistentListOf())
    return result
}
