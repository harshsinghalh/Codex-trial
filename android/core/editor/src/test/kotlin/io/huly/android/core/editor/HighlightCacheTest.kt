// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import io.huly.android.core.designsystem.light
import io.huly.android.core.designsystem.oled
import io.huly.android.core.enginebridge.Span
import io.huly.android.core.enginebridge.markup
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HighlightCacheTest {
    private val cache = HighlightCache()
    private val line =
        markup("""{"type":"paragraph","key":"p","content":[{"type":"text","key":"t","text":"val a = 1"}]}""")
            .children
            .single()

    @Test
    fun usesTheSameResultAfterScrollingAndInvalidatesRemoteChangesAtTheSameClock() {
        val saved = cache.render(line, 11, oled, true)
        assertTrue(saved.spanStyles.isNotEmpty())
        assertEquals(listOf(0 to 3, 8 to 9), saved.spanStyles.map { it.start to it.end })
        assertSame(saved, cache.render(line.copy(path = persistentListOf(3u)), 12, oled, true))
        val remote = line.copy(text = "val b = 2")
        val updated = cache.render(remote, 12, oled, true)
        assertEquals(remote.text, updated.text)
        val emphasis = remote.copy(marks = persistentListOf(Span(0, 3, "bold", "{}")))
        assertEquals(updated.spanStyles.size + 1, cache.render(emphasis, 12, oled, true).spanStyles.size)
        assertTrue(cache.render(line, 12, oled, false).spanStyles.isEmpty())
    }

    @Test
    fun separatesThemesAndDoesNotRetainOlderOrOversizedEntries() {
        val saved = cache.render(line, 20, light, true)
        val next = cache.render(line, 21, oled, true)
        assertNotSame(saved, next)
        cache.render(line, 20, light, true)
        assertSame(next, cache.render(line, 21, oled, true))
        val huge = line.copy(id = "huge", text = "a".repeat(cache.maxSize()))
        assertEquals(huge.text, cache.render(huge, 30, oled, false).text)
        assertNull(cache.get("huge"))
        repeat(750) { cache.render(line.copy(id = "id$it"), 30, oled, true) }
        assertNull(cache.get(line.id))
        assertTrue(cache.size() <= cache.maxSize())
    }
}
