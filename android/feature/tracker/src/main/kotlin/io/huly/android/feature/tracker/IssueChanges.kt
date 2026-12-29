// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.CollectionLink
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.documentId
import org.json.JSONArray
import org.json.JSONObject

internal const val ROOT = "tracker:ids:NoParent"

internal enum class Priority { None, Urgent, High, Medium, Low }

internal data class InitialReferences(
    val component: String = "",
    val milestone: String = "",
) {
    fun valid(catalog: Catalog): Boolean =
        catalog.writable && catalog.components.containsOrEmpty(component) &&
            catalog.milestones.containsOrEmpty(milestone)

    private fun Options.containsOrEmpty(id: String) = id.isEmpty() || items.any { it.id == id }
}

internal data class NewIssue(
    val project: Record,
    val kind: Record,
    val title: String,
    val status: String,
    val parent: Record? = null,
    val priority: Priority = Priority.None,
    val references: InitialReferences = InitialReferences(),
) {
    private fun validate(rank: String) {
        require(title.isNotBlank() && rank.isNotBlank() && status.isNotBlank())
        require(project.type == PROJECT && kind.type == KIND)
        require(project.attr("identifier").isNotBlank() && project.attr("type").isNotBlank())
        require(kind.attr("ofClass").ifBlank { ISSUE } == ISSUE)
        require(status in kind.statuses() && kind.attr("parent") == project.attr("type"))
        require(parent == null || parent.attr("space") == project.id && parent.type == ISSUE)
        val forbidden = if (parent == null) "subtask" else "task"
        require(kind.attr("kind") != forbidden)
    }

    suspend fun reserve(
        rank: String,
        number: suspend (String) -> Long,
    ): Change {
        validate(rank)
        return create(number(project.id), rank)
    }

    fun create(
        number: Long,
        rank: String,
    ): Change {
        validate(rank)
        require(number > 0)
        val prefix = project.attr("identifier")
        val value =
            JSONObject()
                .put("title", title.trim())
                .put("kind", kind.id)
                .put("number", number)
                .put("identifier", "$prefix-$number")
                .put("status", status)
                .put("priority", priority.ordinal)
                .put("rank", rank)
                .put("component", references.component.ifEmpty { JSONObject.NULL })
                .put("milestone", references.milestone.ifEmpty { JSONObject.NULL })
                .put("parents", ancestors())
                .put("childInfo", JSONArray())
                .put("relations", JSONArray())
        listOf(
            "description",
            "assignee",
            "dueDate",
        ).forEach { value.put(it, JSONObject.NULL) }
        listOf(
            "comments",
            "subIssues",
            "estimation",
            "reportedTime",
            "remainingTime",
            "reports",
        ).forEach { value.put(it, 0) }
        val link = CollectionLink(parent?.id ?: ROOT, parent?.type ?: ISSUE, "subIssues")
        return Change(documentId(), ISSUE, project.id, value.toString(), true, link)
    }

    private fun ancestors(): JSONArray {
        val values = JSONArray()
        parent?.let { issue ->
            values.put(
                JSONObject()
                    .put("parentId", issue.id)
                    .put("parentTitle", issue.title)
                    .put("space", project.id)
                    .put("identifier", issue.attr("identifier")),
            )
            val prior = JSONObject(issue.json).optJSONArray("parents") ?: JSONArray()
            for (i in 0 until prior.length()) values.put(prior.getJSONObject(i))
        }
        return values
    }
}
