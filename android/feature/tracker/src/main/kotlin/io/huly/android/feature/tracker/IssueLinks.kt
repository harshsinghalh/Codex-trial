// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

private const val LINK_PAGE = 50

internal data class IssueLink(
    val label: String,
    val id: String,
    val type: String,
)

internal fun Record.directLinks(): PersistentList<IssueLink> {
    val data = JSONObject(json)
    val parent = attr("attachedTo")
    val links = mutableListOf<IssueLink>()
    if (parent.isNotBlank() && parent != ROOT && parent != id) links += IssueLink("Parent", parent, ISSUE)
    listOf("relations" to "Related", "blockedBy" to "Blocked by").forEach { (field, label) ->
        val values = data.optJSONArray(field) ?: JSONArray()
        for (index in 0 until values.length()) {
            val item = values.optJSONObject(index) ?: continue
            val target = (item.opt("_id") as? String).orEmpty()
            val kind = item.opt("_class") as? String ?: ISSUE
            if (target.isNotBlank() && target != id) links += IssueLink(label, target, kind)
        }
    }
    return links.distinct().toPersistentList()
}

internal fun List<IssueLink>.targetQuery(): Query? {
    val ids = filter { it.type == ISSUE }.map { it.id }.distinct()
    if (ids.isEmpty()) return null
    require(ids.size <= LINK_PAGE)
    val filter = JSONObject().put("_id", JSONObject().put("\$in", JSONArray(ids)))
    return Query(ISSUE, filter.toString(), """{"sort":{"_id":1},"limit":${ids.size}}""")
}

internal enum class IssueRelation(
    val label: String,
    val sort: String,
) {
    Children("Sub-issues", "rank"),
    Blocks("Blocks", "_id"),
    ;

    fun query(
        id: String,
        count: Int,
    ): Query {
        require(id.isNotBlank() && count > 0)
        val filter =
            when (this) {
                Children -> JSONObject().put("attachedTo", id)
                Blocks -> JSONObject().put("blockedBy", JSONObject().put("_id", id).put("_class", ISSUE))
            }
        val options = JSONObject().put("sort", JSONObject().put(sort, 1)).put("limit", count + 1)
        return Query(ISSUE, filter.toString(), options.toString())
    }
}

@Composable
internal fun IssueLinks(
    record: Record,
    client: Collaboration,
    work: Operations,
    choose: (String) -> Unit,
    add: () -> Unit,
) {
    val links = remember(record) { record.directLinks() }
    if (links.isNotEmpty()) {
        var start by rememberSaveable(record.id) { mutableIntStateOf(0) }
        val offset = start.coerceAtMost(links.lastIndex / LINK_PAGE * LINK_PAGE)
        val page = links.drop(offset).take(LINK_PAGE).toPersistentList()
        val request = page.targetQuery()
        val targets =
            request?.let { query ->
                work.rows(query.parameters(), "Could not load linked issues") { client.watch(query) }
            }
        LinkRows(page, targets.orEmpty().toPersistentList(), choose)
        Row {
            if (offset > 0) {
                TextButton(onClick = { start = offset - LINK_PAGE }) { Text("Previous links") }
            }
            if (offset + LINK_PAGE < links.size) {
                TextButton(onClick = { start = offset + LINK_PAGE }) { Text("Next links") }
            }
        }
    }
    Row {
        Text(IssueRelation.Children.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = add) { Text("Add sub-issue") }
    }
    IssueRelation.Children.relatedRows(record.id, client, work, choose)
    var show by rememberSaveable(record.id) { mutableStateOf(false) }
    TextButton(onClick = { show = !show }) { Text(if (show) "Hide blocked issues" else "Show issues this blocks") }
    if (show) IssueRelation.Blocks.relatedRows(record.id, client, work, choose)
}

@Composable
internal fun LinkRows(
    links: PersistentList<IssueLink>,
    targets: PersistentList<Record>,
    choose: (String) -> Unit,
) {
    val byId = remember(targets) { targets.filter { it.type == ISSUE }.associateBy { it.id } }
    links.forEach { link ->
        val target = byId[link.id]?.takeIf { link.type == ISSUE }
        if (target == null) {
            Text(link.label + " · " + link.id)
        } else {
            TextButton(onClick = { choose(target.id) }) { Text(link.label + " · " + target.title) }
        }
    }
}

@Composable
private fun IssueRelation.relatedRows(
    id: String,
    client: Collaboration,
    work: Operations,
    choose: (String) -> Unit,
) {
    var count by rememberSaveable(id) { mutableIntStateOf(LINK_PAGE) }
    val request = remember(id, count) { query(id, count) }
    val matches = work.rows(request.parameters(), "Could not load issue links") { client.watch(request) }
    val page = matches.take(count).filter { it.id != id }
    val inverse = this == IssueRelation.Blocks
    if (inverse && page.isEmpty()) Text("No blocked issues loaded.")
    page.forEach { row ->
        val title = if (inverse) label + " · " + row.title else row.title
        TextButton(onClick = { choose(row.id) }) { Text(title) }
    }
    if (matches.size > count) {
        val action = if (inverse) "Load more blocked issues" else "Load more sub-issues"
        TextButton(onClick = { count += LINK_PAGE }) { Text(action) }
    }
}
