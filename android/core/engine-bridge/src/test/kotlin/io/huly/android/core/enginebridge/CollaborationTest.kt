// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CollaborationTest {
    @Test fun identifiesAccountAliasesAndRejectsCrossAccountData() {
        val raw = """{"uuid":"user","primarySocialId":"me","socialIds":["alias","me"],"role":"READONLYGUEST"}"""
        val user = membership("user", raw)
        assertEquals(setOf("me", "alias"), user.identities)
        assertEquals(true, user.readOnly)
        org.junit.Assert.assertThrows(SecurityException::class.java) { membership("another", raw) }
    }

    @Test fun searchMatchesClientShape() {
        val params = JSONArray(searchParameters("one & two"))
        assertEquals("one & two", params.getJSONObject(0).getString("query"))
        assertEquals(50, params.getJSONObject(1).getInt("limit"))
        val hit =
            fulltext(
                """{"docs":[{"id":"indexId","title":"Test","doc":{"_class":"tracker:class:Issue","_id":"item"}}]}""",
            ).single()
        assertEquals("item", hit.id)
        assertEquals("Test", hit.title)
    }

    @Test fun collectionEnvelopeAndRemoval() {
        val link = CollectionLink("parent", "tracker:class:Issue", "comments")
        val create = Change("child", "chunter:class:ChatMessage", "project", "{}", create = true, link = link)
        val tx = JSONObject(create.envelope("me"))
        assertEquals("parent", tx.getString("attachedTo"))
        assertEquals("comments", tx.getString("collection"))
        assertFalse(tx.has("tx"))
        val remove = JSONObject(create.copy(create = false, remove = true).envelope("me"))
        assertEquals("core:class:TxRemoveDoc", remove.getString("_class"))
        assertFalse(remove.has("operations"))
        assertFalse(remove.has("attributes"))
    }

    @Test fun editorFieldsDoNotCollide() {
        val issue = Record("doc", "tracker:class:Issue", "Title", "{}")
        assertEquals("doc%description", issue.blobKey)
        assertEquals("doc%content", issue.copy(type = "document:class:Document").blobKey)
    }
}
