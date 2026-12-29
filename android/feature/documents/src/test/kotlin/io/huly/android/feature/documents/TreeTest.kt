// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.documents

import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TreeTest {
    private fun node(
        id: String,
        parent: String = ROOT,
    ) = Entry(Record(id, DOCUMENT, id, "{}"), parent, "space", "rank")

    @Test
    fun ancestorsPreventCyclesAndCrossSpaceDrops() {
        val root = node("r")
        val middle = node("m", "r")
        val leaf = node("l", "m")
        val records = persistentListOf(root, middle, leaf)
        assertEquals(listOf(root, middle), ancestry(leaf, records))
        assertFalse(canMove(root, leaf, records))
        assertFalse(canMove(leaf, leaf, records))
        assertTrue(canMove(leaf, root, records))
        assertFalse(canMove(leaf, root.copy(space = "other"), records))
    }

    @Test
    fun incompleteAncestryFailsClosed() {
        val target = node("x", "unseen")
        val current = node("y")
        assertFalse(canMove(current, target, persistentListOf(current, target)))
    }

    @Test
    fun newDocumentStartsWithNoMarkupBlob() {
        val change = createDocument("Plan", "space", ROOT, "rank")
        assertTrue(change.create)
        assertTrue(JSONObject(change.body).isNull("content"))
        assertEquals(ROOT, JSONObject(change.body).getString("parent"))
    }
}
