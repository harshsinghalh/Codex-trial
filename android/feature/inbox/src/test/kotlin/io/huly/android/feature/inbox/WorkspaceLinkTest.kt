// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.inbox

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkspaceLinkTest {
    private val site = "https://team.invalid/front/"

    @Test fun tenantAndWorkspaceAreBound() {
        val link = requireNotNull(workspaceLink("huly://team.invalid/front/workbench/alpha/tracker/APP-27", site))
        assertEquals("alpha", link.workspace)
        assertEquals("APP-27", JSONObject(link.query.filter).getString("identifier"))
        val document = requireNotNull(workspaceLink(site + "workbench/beta/document/a-note-21ab", site))
        assertEquals("21ab", JSONObject(document.query.filter).getString("_id"))
    }

    @Test fun pushLinksUseOnlyTheWorkspaceId() {
        val tenant = "ab0de884-5a43-4ea1-9c9b-c65e5562a513"
        val prefix = site + "workbench/$tenant/inbox/"
        val link = requireNotNull(workspaceLink(prefix + "notice:1", site))
        assertEquals(true, link.belongsTo(tenant, "alpha"))
        assertEquals(false, link.belongsTo("different", tenant))
        assertEquals("notification:class:InboxNotification", link.query.type)
        assertEquals("notice:1", JSONObject(link.query.filter).getString("_id"))
        listOf("wrong/extra", "..", "id?x=1", "x%2fy").forEach { assertNull(workspaceLink(prefix + it, site)) }
        assertNull(workspaceLink(site + "workbench/alpha/inbox/id", site))
    }

    @Test fun chatIdentityUsesMessageQuery() {
        val request = requireNotNull(workspaceLink(site + "workbench/team/chunter/room/parent?message=mx", site))
        assertEquals("chunter:class:ThreadMessage", request.query.type)
        assertEquals("mx", JSONObject(request.query.filter).getString("_id"))
    }

    @Test fun untrustedOrAmbiguousTargetsAreRejected() {
        listOf(
            "http://team.invalid/",
            "https://different.invalid/front/",
            "https://team.invalid:55/front/",
            "https://me@team.invalid/front/",
            "https://team.invalid/",
        ).forEach {
            assertNull(workspaceLink(it + "workbench/alpha/document/title-13", site))
        }
        listOf(
            "a%2fb/tracker/APP-4",
            "alpha/chunter/room?message=a&message=b",
            "beta/document/../z",
            "t/other/x",
        ).forEach {
            assertNull(workspaceLink(site + "workbench/" + it, site))
        }
    }
}
