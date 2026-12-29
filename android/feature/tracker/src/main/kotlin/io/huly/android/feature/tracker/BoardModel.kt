// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.patch
import io.huly.android.nativebridge.between
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONObject

internal const val ISSUE = "tracker:class:Issue"
internal const val STATUS = "tracker:class:IssueStatus"
internal const val PROJECT = "tracker:class:Project"
internal const val KIND = "task:class:TaskType"

internal data class Ticket(
    val source: Record,
    val status: String,
    val rank: String,
    val project: String,
    val identifier: String,
    val priority: Int,
    val kind: String,
    val component: String = "",
    val milestone: String = "",
    val assignee: String = "",
)

internal data class Lane(
    val id: String,
    val title: String,
    val cards: PersistentList<Ticket>,
)

internal data class Drop(
    val lane: String,
    val before: String?,
)

internal fun Record.ticket(): Ticket {
    val fields = JSONObject(json)
    return Ticket(
        this,
        fields.getString("status"),
        fields.optString("rank"),
        fields.getString("space"),
        fields.optString("identifier", id),
        fields.optInt("priority"),
        fields.optString("kind"),
        (fields.opt("component") as? String).orEmpty(),
        (fields.opt("milestone") as? String).orEmpty(),
        (fields.opt("assignee") as? String).orEmpty(),
    )
}

internal fun Record.statuses(): List<String> {
    val values = JSONObject(json).optJSONArray("statuses") ?: return emptyList()
    return (0 until values.length()).map { values.getString(it) }
}

internal fun lanes(
    issues: List<Ticket>,
    statuses: List<Record>,
    kinds: List<Record>,
): PersistentList<Lane> {
    val names = statuses.associate { it.id to it.title }
    val byStatus = issues.groupBy { it.status }
    val order = (kinds.flatMap { it.statuses() } + byStatus.keys).distinct()
    return order
        .map { status ->
            val cards =
                byStatus[status].orEmpty().sortedWith(
                    compareBy<Ticket> {
                        it.rank.isBlank()
                    }.thenBy { it.rank }.thenBy { it.source.id },
                )
            Lane(status, names[status] ?: status, cards.toPersistentList())
        }.toPersistentList()
}

private fun Ticket.move(
    status: String,
    value: String,
): Change {
    val fields = JSONObject().put("rank", value)
    if (this.status != status) fields.put("status", status)
    return source.patch(fields)
}

// Preserve the surrounding anchors. If adjacent ranks coincide or are absent,
// assign only the duplicate or unranked prefix needed to open the requested gap.
internal fun moveCards(
    ticket: Ticket,
    target: Lane,
    before: String?,
    rank: (String?, String?) -> String = ::between,
): List<Change> {
    val others = target.cards.filterNot { it.source.id == ticket.source.id }
    require(others.all { it.project == ticket.project })
    val index = if (before == null) others.size else others.indexOfFirst { it.source.id == before }
    require(index >= 0)
    val next = others.getOrNull(index)?.rank?.ifBlank { null }
    var first = index
    while (first > 0) {
        val candidate = others[first - 1].rank
        if (candidate.isNotBlank() && (next == null || candidate < next)) break
        first--
    }
    var prev = others.getOrNull(first - 1)?.rank
    val moved = others.subList(first, index) + ticket
    return moved.map { card ->
        val generated = rank(prev, next)
        require(generated.isNotBlank() && generated > prev.orEmpty() && (next == null || generated < next))
        prev = generated
        card.move(target.id, generated)
    }
}
