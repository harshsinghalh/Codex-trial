// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.patch
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONObject

internal enum class ProjectField(
    val label: String,
    val field: String,
    val type: String,
) {
    Component("Component", "component", "tracker:class:Component"),
    Milestone("Milestone", "milestone", "tracker:class:Milestone"),
    ;

    fun query(
        project: String,
        limit: Int,
    ): Query {
        require(project.isNotBlank() && limit > 0)
        val filter = JSONObject().put("space", project)
        val options = JSONObject().put("sort", JSONObject().put("_id", 1)).put("limit", limit + 1)
        return Query(type, filter.toString(), options.toString())
    }

    fun choices(
        rows: List<Record>,
        project: String,
    ): PersistentList<Choice> =
        rows
            .filter { it.type == type && it.id.isNotBlank() && it.attr("space") == project }
            .map { Choice(it.id, it.title, if (this == Milestone) it.stage() else null) }
            .sortedBy { it.label.lowercase() }
            .toPersistentList()
}

private val stages = listOf("Planned", "In progress", "Completed", "Canceled")

private fun Record.stage() = stages.getOrNull(JSONObject(json).optInt("status", -1))

internal data class Choice(
    val id: String?,
    val label: String,
    val detail: String? = null,
)

internal data class Options(
    val items: PersistentList<Choice> = persistentListOf(),
    val more: (() -> Unit)? = null,
) {
    fun label(id: String?): String = items.find { it.id == id }?.label ?: id.orEmpty()

    fun withEmpty(filter: Boolean): Options {
        val unassigned = items.add(0, Choice("", "Unassigned"))
        return copy(items = if (filter) unassigned.add(0, Choice(null, "Any")) else unassigned)
    }
}

internal data class Catalog(
    val project: Record,
    val member: Membership?,
    val components: Options,
    val milestones: Options,
    val people: Options = Options(),
) {
    val writable get() =
        member?.readOnly == false && project.type == PROJECT &&
            !JSONObject(project.json).optBoolean("archived")

    fun options(field: ProjectField) = if (field == ProjectField.Component) components else milestones

    fun assign(
        rows: List<Record>,
        field: ProjectField,
        id: String,
    ): List<Change> {
        require(writable && project.id.isNotBlank())
        require(rows.isNotEmpty() && rows.distinctBy { it.id }.size == rows.size)
        require(rows.all { it.type == ISSUE && it.attr("space") == project.id })
        val changed = rows.filter { it.attr(field.field) != id }
        if (changed.isEmpty()) return emptyList()
        require(id.isEmpty() || options(field).items.any { it.id == id })
        val patch = JSONObject().put(field.field, id.ifEmpty { JSONObject.NULL })
        return changed.map { it.patch(patch) }
    }
}

internal fun IssueView.grouped(
    tickets: List<Ticket>,
    statuses: List<Lane>,
    catalog: Catalog,
    search: String,
): PersistentList<Lane> {
    val matches = tickets.filter { it.identifier.contains(search, true) || it.source.title.contains(search, true) }
    val labels =
        when (group) {
            Grouping.Status -> statuses.map { Choice(it.id, it.title) }
            Grouping.Priority -> Priority.entries.map { Choice(it.ordinal.toString(), it.name) }
            Grouping.Assignee -> catalog.people.items
            Grouping.Component -> catalog.components.items
            Grouping.Milestone -> catalog.milestones.items
            Grouping.None -> listOf(Choice("", "All issues"))
        }
    val byId = matches.groupBy { key(it) }
    val names = labels.associate { it.id to it.label }
    val keys = labels.mapNotNull { it.id } + byId.keys.sorted()
    return keys
        .distinct()
        .mapNotNull { id ->
            val title = names[id] ?: id.ifEmpty { "Unassigned" }
            byId[id]?.let { Lane(id, title, it.toPersistentList()) }
        }.toPersistentList()
}

private fun IssueView.key(ticket: Ticket): String =
    when (group) {
        Grouping.Status -> ticket.status
        Grouping.Priority -> ticket.priority.toString()
        Grouping.Assignee -> ticket.assignee
        Grouping.Component -> ticket.component
        Grouping.Milestone -> ticket.milestone
        Grouping.None -> ""
    }
