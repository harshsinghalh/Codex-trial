// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

@Immutable
data class HulyColors(
    val isDark: Boolean,
    val isOled: Boolean,
    val canvas: Color,
    val surface1: Color,
    val surface2: Color,
    val surface3: Color,
    val surfaceGlass: Color,
    val borderHairline: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accentPrimary: Color,
    val accentOnPrimary: Color,
    val accentSubtle: Color,
    val accentWarm: Color,
    val statusBacklog: Color,
    val statusTodo: Color,
    val statusInProgress: Color,
    val statusDone: Color,
    val statusCanceled: Color,
    val priorityUrgent: Color,
    val priorityHigh: Color,
    val priorityMedium: Color,
    val priorityLow: Color,
    val presenceDnd: Color,
    val presenceAway: Color,
)

val LocalHulyColors = staticCompositionLocalOf<HulyColors> { error("Wrap content in HulyTheme") }

val oled =
    HulyColors(
        isDark = true,
        isOled = true,
        canvas = Color(0xFF000000),
        surface1 = Color(0xFF0B0C0F),
        surface2 = Color(0xFF14161B),
        surface3 = Color(0xFF1E2129),
        surfaceGlass = Color(0xD10B0C0F),
        borderHairline = Color(0x1FFFFFFF),
        borderStrong = Color(0x33FFFFFF),
        textPrimary = Color(0xFFF5F7FA),
        textSecondary = Color(0xFFA3AAB8),
        textMuted = Color(0xFF69707D),
        accentPrimary = Color(0xFF4F75FF),
        accentOnPrimary = Color(0xFFFFFFFF),
        accentSubtle = Color(0x294F75FF),
        accentWarm = Color(0xFFFF7A3D),
        statusBacklog = Color(0xFF8E96A4),
        statusTodo = Color(0xFFD1D5DB),
        statusInProgress = Color(0xFFF5B841),
        statusDone = Color(0xFF38C976),
        statusCanceled = Color(0xFFEF5350),
        priorityUrgent = Color(0xFFFF5C5C),
        priorityHigh = Color(0xFFFF8F3D),
        priorityMedium = Color(0xFFF5C443),
        priorityLow = Color(0xFF60A5FA),
        presenceDnd = Color(0xFFF43F5E),
        presenceAway = Color(0xFFFBBF24),
    )
val dark =
    HulyColors(
        isDark = true,
        isOled = false,
        canvas = Color(0xFF111215),
        surface1 = Color(0xFF191B20),
        surface2 = Color(0xFF22252C),
        surface3 = Color(0xFF2C303A),
        surfaceGlass = Color(0xD1191B20),
        borderHairline = Color(0x1AFFFFFF),
        borderStrong = Color(0x2EFFFFFF),
        textPrimary = Color(0xFFF2F4F8),
        textSecondary = Color(0xFFA0A7B5),
        textMuted = Color(0xFF6E7685),
        accentPrimary = Color(0xFF4F75FF),
        accentOnPrimary = Color(0xFFFFFFFF),
        accentSubtle = Color(0x294F75FF),
        accentWarm = Color(0xFFFF7A3D),
        statusBacklog = Color(0xFF8E96A4),
        statusTodo = Color(0xFFD1D5DB),
        statusInProgress = Color(0xFFF5B841),
        statusDone = Color(0xFF38C976),
        statusCanceled = Color(0xFFEF5350),
        priorityUrgent = Color(0xFFFF5C5C),
        priorityHigh = Color(0xFFFF8F3D),
        priorityMedium = Color(0xFFF5C443),
        priorityLow = Color(0xFF60A5FA),
        presenceDnd = Color(0xFFF43F5E),
        presenceAway = Color(0xFFFBBF24),
    )
val light =
    HulyColors(
        isDark = false,
        isOled = false,
        canvas = Color(0xFFF6F7F9),
        surface1 = Color(0xFFFFFFFF),
        surface2 = Color(0xFFF1F3F6),
        surface3 = Color(0xFFE6E9EF),
        surfaceGlass = Color(0xD9FFFFFF),
        borderHairline = Color(0x140F172A),
        borderStrong = Color(0x290F172A),
        textPrimary = Color(0xFF0F131A),
        textSecondary = Color(0xFF4B5565),
        textMuted = Color(0xFF7A8494),
        accentPrimary = Color(0xFF3559E0),
        accentOnPrimary = Color(0xFFFFFFFF),
        accentSubtle = Color(0x1A3559E0),
        accentWarm = Color(0xFFE05A1E),
        statusBacklog = Color(0xFF6B7280),
        statusTodo = Color(0xFF374151),
        statusInProgress = Color(0xFFD97706),
        statusDone = Color(0xFF15803D),
        statusCanceled = Color(0xFFDC2626),
        priorityUrgent = Color(0xFFDC2626),
        priorityHigh = Color(0xFFEA580C),
        priorityMedium = Color(0xFFCA8A04),
        priorityLow = Color(0xFF2563EB),
        presenceDnd = Color(0xFFE11D48),
        presenceAway = Color(0xFFD97706),
    )

private const val OFFSET = 0.05f
private const val MINIMUM = 7f
private const val STEPS = 32

fun Color.contrast(other: Color): Float {
    val a = luminance()
    val b = other.luminance()
    return (maxOf(a, b) + OFFSET) / (minOf(a, b) + OFFSET)
}

fun Color.legible(surface: Color): Color {
    val end = if (Color.Black.contrast(surface) > Color.White.contrast(surface)) Color.Black else Color.White
    return (0..STEPS)
        .asSequence()
        .map { lerp(this, end, it.toFloat() / STEPS) }
        .firstOrNull { it.contrast(surface) >= MINIMUM } ?: end
}
