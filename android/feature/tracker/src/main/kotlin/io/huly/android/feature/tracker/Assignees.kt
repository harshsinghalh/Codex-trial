// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONArray
import org.json.JSONObject

private const val PERSON = "contact:class:Person"
private const val PEOPLE_PAGE = 200

// Project members are account UUIDs. Issue assignees are Person document IDs.
internal data class AssigneeRefs(
    val accounts: PersistentList<String>,
    val people: PersistentList<String>,
) {
    fun query(limit: Int): Query? {
        require(limit > 0)
        val clauses = JSONArray()
        if (accounts.isNotEmpty()) clauses.put(inList("personUuid", accounts))
        if (people.isNotEmpty()) clauses.put(inList("_id", people))
        if (clauses.length() == 0) return null
        val filter = if (clauses.length() == 1) clauses.getJSONObject(0) else JSONObject().put("\$or", clauses)
        val options = JSONObject().put("sort", JSONObject().put("_id", 1)).put("limit", limit + 1)
        return Query(PERSON, filter.toString(), options.toString())
    }

    private fun inList(
        key: String,
        values: List<String>,
    ) = JSONObject().put(key, JSONObject().put("\$in", JSONArray(values)))

    fun choices(rows: List<Record>): PersistentList<Choice> {
        val ids = people.toSet()
        val members = accounts.toSet()
        return rows
            .asSequence()
            .filter { it.type == PERSON && (it.id in ids || it.attr("personUuid") in members) }
            .distinctBy { it.id }
            .map { Choice(it.id, it.personName()) }
            .sortedBy { it.label.lowercase() }
            .toList()
            .toPersistentList()
    }
}

private fun Record.personName(): String {
    val name = attr("name").ifBlank { title }
    val display = if (',' in name) name.substringAfter(',').trim() + " " + name.substringBefore(',').trim() else name
    return display.trim().ifBlank { id }
}

internal fun Record.assigneeRefs(
    tickets: List<Ticket>,
    current: String?,
): AssigneeRefs {
    val members = JSONObject(json).optJSONArray("members") ?: JSONArray()
    val accounts = (0 until members.length()).mapNotNull { members.opt(it) as? String }
    val ids = tickets.filter { it.project == id }.map { it.assignee } + current.orEmpty()
    return AssigneeRefs(accounts.distinctIds(), ids.distinctIds())
}

private fun List<String>.distinctIds() = filter(String::isNotBlank).distinct().sorted().toPersistentList()

@Composable
internal fun Catalog.withPeople(
    tickets: PersistentList<Ticket>,
    current: String?,
    client: Collaboration,
    work: Operations,
): Catalog {
    var limit by rememberSaveable(project.id) { mutableIntStateOf(PEOPLE_PAGE) }
    val refs = remember(project, tickets, current) { project.assigneeRefs(tickets, current) }
    val request = remember(refs, limit) { refs.query(limit) } ?: return this
    val rows = work.rows(request.parameters(), "Could not load assignee names") { client.watch(request) }
    val choices = remember(refs, rows, limit) { refs.choices(rows.take(limit)) }
    return copy(people = Options(choices, if (rows.size > limit) ({ limit += PEOPLE_PAGE }) else null))
}
