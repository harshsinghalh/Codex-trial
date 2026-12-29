// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionTest {
    @Test
    fun uniqueIdsFollowCoreFormat() {
        val ids = List(1000) { documentId() }
        assertEquals(ids.size, ids.distinct().size)
        assertTrue(ids.all { Regex("[0-9a-f]{24}").matches(it) })
    }

    @Test
    fun changeUsesPrimarySocialIdAndScope() {
        val change = Change("x", "document:class:Document", "space", """{"parent":"y"}""")
        val update = JSONObject(change.envelope("user"))
        assertEquals("user", update.getString("modifiedBy"))
        assertEquals("y", update.getJSONObject("operations").getString("parent"))
        assertEquals("space", update.getString("objectSpace"))
        val create = JSONObject(change.copy(create = true).envelope("user"))
        assertEquals("core:class:TxCreateDoc", create.getString("_class"))
        assertEquals("user", create.getString("createdBy"))
    }
}
