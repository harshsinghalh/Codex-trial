// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import io.huly.android.core.enginebridge.Query
import io.huly.android.feature.tracker.IssueWindow

internal enum class Domain(
    val label: String,
    val kind: String,
) {
    Issues("Issues", "tracker:class:Issue"),
    Messages("Channels", "chunter:class:Channel"),
    Inbox("Inbox", "notification:class:InboxNotification"),
    Documents("Docs", "document:class:Document"),
    Calendar("Calendar", "calendar:class:Event"),
    Drive("Drive", "drive:class:Resource"),
    Time("Tasks", "time:class:ToDo"),
    Contacts("People", "contact:class:Person"),
    Employees("Employees", "contact:mixin:Employee"),
    Organizations("Organizations", "contact:class:Organization"),
    Recruit("Applicants", "recruit:class:Applicant"),
    Hr("Time off & departments", "hr:class:Request"),
    Office("Virtual office", "love:class:Room"),
    Cards("Cards", "card:class:Card"),
    Views("Views", "view:class:FilteredView"),
    Reports("Time reports", "tracker:class:TimeSpendReport"),
    Direct("Direct messages", "chunter:class:DirectMessage"),
    ;

    fun page(
        account: String,
        issues: IssueWindow = IssueWindow(),
    ): Query =
        when (this) {
            Inbox ->
                Query(
                    kind,
                    org.json
                        .JSONObject()
                        .put("user", account)
                        .toString(),
                    """{"sort":{"modifiedOn":-1},"limit":500}""",
                )
            Issues -> issues.query()
            else -> Query(kind)
        }
}
