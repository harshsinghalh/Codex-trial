// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import io.huly.android.core.security.scope
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxAlertTest {
    private val notice =
        JSONObject(
            """{"_id":"n","user":"me","isViewed":false,
              "objectClass":"tracker:class:Issue","intlParams":{"title":"Server","message":"Hi"}}""",
        )

    private fun parse(row: JSONObject = notice) = eligibleAlert("[$row]", "me", "n")

    @Test fun scopesUnreadQueriesAndSortsNewestFirst() {
        val request = JSONArray(alertQuery("me", "n").parameters())
        val filter = request.getJSONObject(1)
        assertEquals("me", filter.getString("user"))
        assertEquals("n", filter.getString("_id"))
        assertFalse(filter.getBoolean("isViewed"))
        assertTrue(filter.getJSONObject("archived").getBoolean("\$ne"))
        assertEquals(-1, request.getJSONObject(2).getJSONObject("sort").getInt("modifiedOn"))
        assertEquals(1, request.getJSONObject(2).getInt("limit"))
        assertFalse(JSONObject(alertQuery("me", null).filter).has("_id"))
    }

    @Test fun rejectsForeignReadArchivedAndMismatchedResults() {
        assertNull(eligibleAlert("[$notice]", "other", "n"))
        assertNull(eligibleAlert("[$notice]", "me", "else"))
        assertNull(parse(notice.put("isViewed", true)))
        assertNull(parse(notice.put("isViewed", false).put("archived", true)))
        assertNull(eligibleAlert("[]", "me", null))
        assertNull(eligibleAlert("[${notice.put("archived",false).put("_id","..")}]", "me", null))
    }

    @Test fun takesContentFromLiveRowAndLimitsReplies() {
        assertEquals(InboxAlert("n", "Server", "Hi", true), parse())
        notice.put("objectClass", "document:class:Document")
        assertFalse(requireNotNull(eligibleAlert("""{"value":[$notice]}""", "me", null)).canReply)
    }

    @Test fun boundsDeduplicationHistoryAndStoresDigests() {
        val items = (0..99).fold(emptyList<String>()) { acc, i -> recentAlerts(acc, "item$i") }
        assertEquals(64, items.size)
        assertEquals(scope("item99"), items.first())
        assertEquals(items, recentAlerts(items, "item99"))
        assertFalse(items.contains("item99"))
        assertFalse(items.contains(scope("item0")))
    }
}
