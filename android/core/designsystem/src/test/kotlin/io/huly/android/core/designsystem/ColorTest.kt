// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.designsystem

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorTest {
    @Test
    fun primaryAndAccessibleSecondaryAreReadable() {
        for (tokens in listOf(oled, dark, light)) {
            for (surface in listOf(tokens.canvas, tokens.surface1, tokens.surface2, tokens.surface3)) {
                assertTrue(tokens.textPrimary.contrast(surface) > 7f)
                assertTrue(tokens.textSecondary.legible(surface).contrast(surface) >= 7f)
                assertTrue(tokens.accentPrimary.legible(surface).contrast(surface) >= 7f)
            }
        }
    }

    @Test
    fun preservesBrandPalette() {
        assertEquals(oled.canvas, Color.Black)
        assertEquals(oled.statusTodo, dark.statusTodo)
        assertEquals(light.priorityUrgent, Color(0xFFDC2626))
        assertEquals(Color.White, light.surface1)
    }

    @Test
    fun largerTextTakesPrecedence() {
        assertEquals(DensityMode.Accessible, densityFor(1.3f, true))
        assertEquals(DensityMode.Accessible, densityFor(2f, false))
        assertEquals(DensityMode.Comfortable, densityFor(1f, false))
        assertEquals(DensityMode.Compact, densityFor(1f, true))
    }
}
