// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkupTest {
    @Test
    fun replacementsRespectCodePointBoundaries() {
        assertEquals(Replacement(1, 3, "😎"), replacement("a😋x", "a😎x"))
        assertEquals(Replacement(1, 3, ""), replacement("a👋x", "ax"))
        assertEquals(Replacement(0, 0, "अ"), replacement("", "अ"))
        assertEquals(Replacement(2, 2, "x"), replacement("ba", "bax"))
    }

    @Test
    fun markedRunsShareTheirXmlPath() {
        val root =
            markup(
                """
                {"type":"doc","content":[{"key":"p","type":"paragraph","content":[
                {"key":"a","type":"text","text":"🎨","marks":[{"type":"bold"}]},
                {"key":"a","type":"text","text":"ok","marks":[{"type":"italic"}]},
                {"key":"b","type":"futureDiagram","attrs":{"nested":{"typed":true}}},
                {"key":"c","type":"text","text":"final"}]}]}
                """.trimIndent(),
            )
        val first = root.editable("a")
        assertEquals("🎨ok", first.text)
        assertEquals(2, first.marks.last().start)
        assertEquals(listOf(0u, 2u), root.editable("c").path)
        assertTrue(requireNotNull(root.find("b")).raw.contains("typed"))
    }
}
