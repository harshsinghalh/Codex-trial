// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandsTest {
    @Test
    fun commandMenuFindsOrderedSubsequences() {
        assertTrue(Command.H2.matches("Hd2"))
        val command = JSONObject(Command.H2.newBlock(4).command)
        assertEquals(2, command.getInt("level"))
        assertEquals(5, command.getInt("index"))
    }

    @Test
    fun menusCanAppendToEmptyDocuments() {
        Command.entries.forEach {
            val body = JSONObject(it.newBlock(null).command)
            assertEquals("insert", body.getString("op"))
            assertEquals(it.type, body.getString("type"))
        }
    }
}
