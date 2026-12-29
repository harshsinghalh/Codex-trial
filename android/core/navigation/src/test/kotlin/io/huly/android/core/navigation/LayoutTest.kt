// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    @Test
    fun breakpointsAreInclusive() {
        assertEquals(Width.Phone, widthFor(599))
        assertEquals(Width.Medium, widthFor(600))
        assertEquals(Width.Expanded, widthFor(840))
        assertEquals(Width.Desktop, widthFor(1200))
    }

    @Test
    fun creaseExcludesBothColumns() {
        val panes = divide(870f, Fold(424f, 446f))
        assertEquals(424f, 72f + panes.list, 0f)
        assertEquals(22f, panes.gutter, 0f)
    }

    @Test
    fun dragCannotCollapseDetail() {
        val panes = divide(1200f, null, 1000f, 1000f)
        assertTrue(1200 - 64 - panes.list - panes.inspector - 2 * panes.gutter >= 160)
    }
}
