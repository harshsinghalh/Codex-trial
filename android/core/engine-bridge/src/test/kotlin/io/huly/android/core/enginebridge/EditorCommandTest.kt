// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import io.huly.android.nativebridge.BridgeException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EditorCommandTest {
    private val insertion = """{"op":"insert","type":"table","index":1}"""
    private val request = EditorAction.Structure(insertion, "line", EditorAction.Replace("line", "/table", ""))
    private val line = """{"type":"text","key":"line","text":"/table"}"""
    private val parent = """{"type":"paragraph","key":"p","content":[$line]}"""

    @Test
    fun movedSourceIsResolvedByIdentityBeforeInserting() {
        val root = markup("""{"type":"doc","content":[{"type":"horizontalRule","key":"new"},$parent]}""")
        val command = JSONObject(request.resolve(root))
        assertEquals(2, command.getInt("index"))
        assertEquals("[1,0]", command.getJSONArray("path").toString())
        assertEquals("/table", command.getString("consume"))
    }

    @Test
    fun aParagraphThatWasEmptyWhenTypingStartedResolvesItsNewTextChild() {
        val root = markup("""{"type":"doc","content":[$parent]}""")
        val action = EditorAction.Structure(insertion, "p", EditorAction.Replace("p", "/table", ""))
        assertEquals("[0,0]", JSONObject(action.resolve(root)).getJSONArray("path").toString())
    }

    @Test
    fun changedTextAndReplacedNodesBlockLatePickerResults() {
        for (changed in listOf(parent.replace("/table", "keep"), parent.replace("line", "new"))) {
            val root = markup("""{"type":"doc","content":[$changed]}""")
            assertThrows(BridgeException.Conflict::class.java) { request.resolve(root) }
        }
    }
}
