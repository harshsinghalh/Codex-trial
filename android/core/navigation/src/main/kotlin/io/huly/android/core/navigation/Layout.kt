// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.navigation

import androidx.compose.runtime.Immutable

enum class Width(
    val rail: Int,
    val initialList: Int,
) {
    Phone(0, 0),
    Medium(72, 320),
    Expanded(72, 340),
    Desktop(64, 360),
}

private const val MEDIUM = 600
private const val EXPANDED = 840
private const val DESKTOP = 1200

fun widthFor(dp: Int) =
    when {
        dp < MEDIUM -> Width.Phone
        dp < EXPANDED -> Width.Medium
        dp < DESKTOP -> Width.Expanded
        else -> Width.Desktop
    }

@Immutable
data class Fold(
    val start: Float,
    val end: Float,
)

@Immutable
data class Division(
    val list: Float,
    val gutter: Float,
    val inspector: Float,
    val adjustable: Boolean,
)

private const val CONTROL = 6f
private const val MINIMUM = 160f
private const val MAX_LIST = 500f
private const val MAX_INSPECTOR = 420f
private const val IDEAL_INSPECTOR = 320f

fun divide(
    width: Float,
    fold: Fold?,
    listDelta: Float = 0f,
    inspectorDelta: Float = 0f,
): Division {
    val form = widthFor(width.toInt())
    val left = fold?.start?.minus(form.rail) ?: 0f
    return when {
        fold != null && left >= MINIMUM && width - fold.end >= MINIMUM ->
            Division(left, (fold.end - fold.start).coerceAtLeast(0f), 0f, false)
        form == Width.Phone -> Division(0f, 0f, 0f, false)
        form == Width.Desktop -> {
            val list = (form.initialList + listDelta).coerceIn(MINIMUM, MAX_LIST)
            val side = (IDEAL_INSPECTOR + inspectorDelta).coerceIn(MINIMUM, MAX_INSPECTOR)
            Division(list, CONTROL, side, true)
        }
        else -> Division(form.initialList.toFloat(), 1f, 0f, false)
    }
}
