// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import androidx.compose.runtime.Immutable
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.match
import io.huly.android.core.enginebridge.patch
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONArray
import org.json.JSONObject

internal const val VACANCY = "recruit:class:Vacancy"
internal const val APPLICANT = "recruit:class:Applicant"
internal const val REVIEW = "recruit:class:Review"
internal const val OPINION = "recruit:class:Opinion"
internal const val TYPE = "task:class:TaskType"
internal const val STATUS = "core:class:Status"

@Immutable
internal data class Stage(
    val id: String,
    val name: String,
)

@Immutable
internal data class ApplicationCard(
    val row: Record,
    val name: String,
    val choices: PersistentList<Stage>,
)

@Immutable
internal data class FunnelColumn(
    val stage: Stage,
    val applications: PersistentList<ApplicationCard>,
)

internal fun Record.archived() = JSONObject(json).optBoolean("archived")

internal fun Record.stages(vacancy: Record): List<String> {
    val typed = type == TYPE && attr("ofClass") == APPLICANT && attr("statusClass") == STATUS
    val belongs = attr("parent").isNotBlank() && attr("parent") == vacancy.attr("type")
    if (!typed || !belongs) return emptyList()
    val raw = JSONObject(json).optJSONArray("statuses") ?: JSONArray()
    return (0 until raw.length()).mapNotNull { raw.opt(it) as? String }.filter(String::isNotBlank).distinct()
}

internal fun funnel(
    vacancy: Record,
    rows: List<Record>,
    kinds: List<Record>,
    statuses: List<Record>,
    candidates: List<Record>,
): PersistentList<FunnelColumn> {
    require(vacancy.type == VACANCY)
    val names = statuses.filter { it.type == STATUS }.associate { it.id to it.title }
    val people = candidates.filter { it.type == PERSON }.associate { it.id to it.displayName() }
    val allowed = kinds.associate { it.id to it.stages(vacancy) }
    val order = compareBy<Record> { it.attr("rank").isBlank() }.thenBy { it.attr("rank") }.thenBy { it.id }
    val groups =
        rows
            .filter { it.type == APPLICANT && it.attr("space") == vacancy.id }
            .sortedWith(order)
            .groupBy { it.attr("status") }
    val states =
        (allowed.values.flatten() + groups.keys).distinct().map { id ->
            Stage(id, names[id] ?: id.ifBlank { "No stage" })
        }
    return states
        .map { stage ->
            val cards =
                groups[stage.id].orEmpty().map { row ->
                    val choices = allowed[row.attr("kind")].orEmpty()
                    val options = states.filter { it.id != stage.id && it.id in choices && it.id in names }
                    val label = people[row.attr("attachedTo")] ?: row.attr("identifier").ifBlank { row.title }
                    ApplicationCard(row, label, options.toPersistentList())
                }
            FunnelColumn(stage, cards.toPersistentList())
        }.toPersistentList()
}

internal fun Record.stageChange(
    expected: Record,
    vacancy: Record,
    kind: Record,
    destination: Record,
): Change {
    require(type == APPLICANT && expected.type == APPLICANT && expected.id == id)
    require(vacancy.type == VACANCY && attr("space") == vacancy.id && !vacancy.archived())
    require(listOf("space", "kind", "status", "attachedTo").all { attr(it) == expected.attr(it) })
    require(kind.id == attr("kind") && destination.id in kind.stages(vacancy))
    require(destination.type == STATUS && destination.id != attr("status"))
    return patch(JSONObject().put("status", destination.id))
}

private suspend fun Collaboration.latest(
    kind: String,
    id: String,
): Record {
    require(id.isNotBlank())
    return data.query(match(kind, "_id", id)).single().also { require(it.id == id && it.type == kind) }
}

internal suspend fun Collaboration.moveApplicant(
    user: Membership,
    row: Record,
    target: String,
) {
    require(!user.readOnly && account == user.account && actor() == user.primary)
    val vacancy = latest(VACANCY, row.attr("space"))
    val kind = latest(TYPE, row.attr("kind"))
    val state = latest(STATUS, target)
    val applicant = latest(APPLICANT, row.id)
    data.write(applicant.stageChange(row, vacancy, kind, state))
}
