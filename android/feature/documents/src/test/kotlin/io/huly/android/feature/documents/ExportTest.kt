// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.documents

import io.huly.android.core.enginebridge.markup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportTest {
    @Test
    fun formattedTextAndUnicode() {
        val tree =
            markup(
                """
                {"type":"doc","content":[{"key":"title","type":"heading","attrs":{"level":2},"content":[
                 {"key":"t","type":"text","text":"गो","marks":[{"type":"bold"}]},
                 {"key":"t","type":"text","text":" 🎨"}]}]}
                """.trimIndent(),
            )
        assertEquals("## **गो** 🎨\n\n", tree.markdown())
    }

    @Test
    fun extensionContentPreservedInCodeFence() {
        val raw = """{"type":"doc","content":[{"key":"1","type":"futureBlock","attrs":{"version":42}}]}"""
        val text = markup(raw).markdown()
        assertTrue(text.contains("futureBlock"))
        assertTrue(text.contains("42"))
    }
}
