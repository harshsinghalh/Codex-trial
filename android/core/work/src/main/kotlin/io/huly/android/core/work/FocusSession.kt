// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import androidx.compose.runtime.Immutable
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.Submission
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.documentId
import io.huly.android.core.enginebridge.timeReport
import io.huly.android.core.security.scope
import org.json.JSONObject
import kotlin.math.roundToLong

private const val SCALE = 1000.0
private const val UNIT_MS = 3600L

@Immutable
data class TimerOwner(
    val profile: String,
    val workspace: String,
    val account: String,
) {
    init {
        require(profile.isNotBlank() && workspace.isNotBlank() && account.isNotBlank())
    }

    val key = scope(profile, workspace, account)

    override fun toString() = "Timer owner"
}

@Immutable
data class TimeTarget(
    val owner: TimerOwner,
    val issue: String,
    val project: String,
    val label: String,
    val actor: String,
    val employee: String?,
) {
    init {
        require(issue.isNotBlank() && project.isNotBlank() && actor.isNotBlank())
        require(employee == null || employee.isNotBlank())
    }

    fun validate(
        user: Membership,
        row: Record,
    ) {
        require(user.account == owner.account && actor == user.primary && !user.readOnly)
        require(row.type == "tracker:class:Issue" && row.id == issue && row.attr("space") == project)
    }

    override fun toString() = "Issue time target"
}

@Immutable
data class FocusSession(
    val target: TimeTarget,
    val date: Long,
    val report: String = documentId(),
    val elapsed: Long = 0,
    val anchor: Long? = null,
    val note: String = "",
    val submission: Submission? = null,
) {
    init {
        require(date > 0 && report.isNotBlank() && elapsed >= 0)
        require(anchor == null || anchor >= 0 && submission == null)
        require(submission == null || submission.actor == target.actor && elapsed >= UNIT_MS)
    }

    val running get() = anchor != null
    val ready get() = elapsed >= UNIT_MS && !running
    val hours get() = (elapsed.toDouble() / UNIT_MS).roundToLong() / SCALE

    fun duration(now: Long): Long {
        val from = anchor ?: return elapsed
        return Math.addExact(elapsed, (now - from).coerceAtLeast(0))
    }

    fun resume(now: Long): FocusSession {
        require(!running && submission == null)
        return copy(anchor = now)
    }

    fun pause(now: Long) = copy(elapsed = duration(now), anchor = null)

    fun prepare(
        text: String,
        at: Long,
    ): FocusSession {
        require(ready)
        if (submission != null) return this
        return copy(note = text.trim(), submission = Submission(documentId(), target.actor, at))
    }

    fun change(
        owner: TimerOwner,
        row: Record,
        user: Membership,
    ): Change {
        require(owner == target.owner)
        target.validate(user, row)
        return row.timeReport(hours, note, target.employee, date, report, requireNotNull(submission))
    }

    override fun toString() = "Focus session"
}

// Never persist a monotonic anchor. A reboot must not add time to a report.
internal fun FocusSession.encode(): String {
    require(!running)
    val result =
        JSONObject()
            .put("owner", target.owner.key)
            .put("issue", target.issue)
            .put("project", target.project)
            .put("label", target.label)
            .put("actor", target.actor)
            .put("employee", target.employee ?: JSONObject.NULL)
            .put("date", date)
            .put("report", report)
            .put("elapsed", elapsed)
            .put("note", note)
    submission?.let { result.put("tx", it.transactionId).put("at", it.timestamp) }
    return result.toString()
}

internal fun TimerOwner.decode(raw: String): FocusSession {
    val data = JSONObject(raw)
    require(data.getString("owner") == key)
    val actor = data.getString("actor")
    val employee = if (data.isNull("employee")) null else data.getString("employee")
    val target =
        TimeTarget(
            this,
            data.getString("issue"),
            data.getString("project"),
            data.getString("label"),
            actor,
            employee,
        )
    val submission = if (data.has("tx")) Submission(data.getString("tx"), actor, data.getLong("at")) else null
    return FocusSession(
        target,
        data.getLong("date"),
        data.getString("report"),
        data.getLong("elapsed"),
        note = data.getString("note"),
        submission = submission,
    )
}
