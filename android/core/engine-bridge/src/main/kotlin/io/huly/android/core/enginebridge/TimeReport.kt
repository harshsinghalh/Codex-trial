// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import org.json.JSONObject

fun Record.timeReport(
    hours: Double,
    description: String,
    employee: String?,
    date: Long = System.currentTimeMillis(),
    reportId: String = documentId(),
    submission: Submission? = null,
): Change {
    require(hours.isFinite() && hours > 0 && date > 0)
    require(type == "tracker:class:Issue" && id.isNotBlank() && attr("space").isNotBlank())
    require(reportId.isNotBlank() && (employee == null || employee.isNotBlank()))
    val value =
        JSONObject()
            .put("employee", employee ?: JSONObject.NULL)
            .put("value", hours)
            .put("description", description)
            .put("date", date)
    val link = CollectionLink(id, type, "reports")
    return Change(
        reportId,
        "tracker:class:TimeSpendReport",
        attr("space"),
        value.toString(),
        true,
        link,
        submission = submission,
    )
}
