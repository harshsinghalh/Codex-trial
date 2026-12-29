// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import io.huly.android.core.enginebridge.Query
import org.json.JSONObject

private const val PAGE_SIZE = 500

enum class Grouping { Status, Assignee, Priority, Component, Milestone, None }

enum class Ordering(
    internal val field: String,
    internal val direction: Int,
    internal val label: String,
) {
    Rank("rank", 1, "Rank"),
    Priority("priority", 1, "Priority"),
    Updated("modifiedOn", -1, "Recently updated"),
    Due("dueDate", 1, "Due date"),
}

// A missing filter means any value. An empty reference means unassigned.
data class IssueView(
    val group: Grouping = Grouping.Status,
    val order: Ordering = Ordering.Rank,
    val status: String? = null,
    val priority: Int? = null,
    val component: String? = null,
    val milestone: String? = null,
    val assignee: String? = null,
) {
    init {
        require(status == null || status.isNotBlank())
        require(priority == null || priority in Priority.entries.indices)
    }

    internal fun encode(): JSONObject =
        JSONObject()
            .put("group", group.name)
            .put("order", order.name)
            .put("status", status)
            .put("priority", priority)
            .put("component", component)
            .put("milestone", milestone)
            .put("assignee", assignee)

    internal fun request(
        project: String,
        count: Int,
    ): Query {
        require(project.isNotBlank())
        val filter = JSONObject().put("space", project).put("status", status).put("priority", priority)
        component?.let { filter.put("component", it.ifEmpty { JSONObject.NULL }) }
        milestone?.let { filter.put("milestone", it.ifEmpty { JSONObject.NULL }) }
        assignee?.let { filter.put("assignee", it.ifEmpty { JSONObject.NULL }) }
        val sort = JSONObject().put(order.field, order.direction)
        val options = JSONObject().put("sort", sort).put("limit", count + 1)
        return Query(ISSUE, filter.toString(), options.toString())
    }
}

internal fun JSONObject.readView() =
    IssueView(
        Grouping.valueOf(getString("group")),
        Ordering.valueOf(getString("order")),
        opt("status") as String?,
        opt("priority") as Int?,
        opt("component") as String?,
        opt("milestone") as String?,
        opt("assignee") as String?,
    )

data class IssueWindow(
    val project: String = "",
    val count: Int = PAGE_SIZE,
    val view: IssueView = IssueView(),
    val board: Boolean = false,
    val filteredCount: Int = PAGE_SIZE,
) {
    init {
        require(count in 1..Int.MAX_VALUE - PAGE_SIZE && filteredCount in 1..Int.MAX_VALUE - PAGE_SIZE)
    }

    fun next() = copy(count = count + PAGE_SIZE)

    // Keep a separate rank window for moves, new issues and the detail pane.
    fun query(): Query {
        if (project.isEmpty()) return Query(ISSUE, options = """{"sort":{"modifiedOn":-1},"limit":1}""")
        return IssueView().request(project, count)
    }

    internal fun show(next: IssueView) = copy(view = next, filteredCount = PAGE_SIZE)

    internal fun moreMatches() = copy(filteredCount = filteredCount + PAGE_SIZE)

    internal fun listQuery(): Query? {
        if (board || project.isBlank() || view == IssueView(group = view.group)) return null
        return view.request(project, filteredCount)
    }

    fun snapshot(): String =
        view
            .encode()
            .put("project", project)
            .put("count", count)
            .put("filteredCount", filteredCount)
            .put("board", board)
            .toString()

    companion object {
        fun restore(raw: String): IssueWindow =
            with(JSONObject(raw)) {
                IssueWindow(
                    getString("project"),
                    getInt("count"),
                    readView(),
                    getBoolean("board"),
                    getInt("filteredCount"),
                )
            }
    }
}
