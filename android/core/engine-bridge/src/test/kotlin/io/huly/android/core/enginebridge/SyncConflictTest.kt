// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncConflictTest {
    private val kind = "tracker:class:Issue"
    private val edit = Change("ticket", kind, "project", """{"title":"My change","rank":"0|hzzzzz:"}""")

    @Test fun offersOnlyTheQueuedFields() {
        val tx = edit.envelope("social")
        val conflict = syncConflict(tx)
        assertEquals(JSONObject(tx).getString("_id"), conflict.transaction)
        val item = conflict.edits.single()
        assertEquals("ticket", item.id)
        assertEquals("Update Issue", item.title)
        assertTrue(item.change.contains("title = My change"))
        assertTrue(item.change.contains("rank = 0|hzzzzz:"))
        assertTrue("social" !in item.change)
    }

    @Test fun aGroupUsesOneDecisionForAllItsChildren() {
        val changes =
            listOf(
                edit,
                edit.copy(id = "added", create = true),
                edit.copy(id = "removed", remove = true),
                edit.copy(id = "tagged", mixin = "custom:mixin:Tag"),
            )
        val tx = groupEnvelope(changes, "social")
        val review = syncConflict(tx)
        assertEquals(JSONObject(tx).getString("_id"), review.transaction)
        assertEquals(changes.map { it.id }, review.edits.map { it.id })
        assertEquals("Create Issue", review.edits[1].title)
        assertEquals("Delete Issue", review.edits[2].title)
        assertTrue(review.edits[2].change.isEmpty())
        assertTrue(review.edits[3].title.contains("custom:mixin:Tag"))
    }

    @Test fun emptyGroupsCannotBeOfferedForDiscard() {
        val empty = """{"_class":"core:class:TxApplyIf","_id":"group","txes":[]}"""
        assertThrows(IllegalArgumentException::class.java) { syncConflict(empty) }
    }
}
