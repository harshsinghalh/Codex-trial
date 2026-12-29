// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalTextApi::class)
private fun family(
    id: Int,
    vararg weights: Int,
) = FontFamily(
    weights.map { weight ->
        Font(id, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    },
)

private val sans = family(R.font.inter, 400, 500, 600, 700)
private val mono = family(R.font.jetbrains_mono, 400, 500, 600)

private fun style(
    size: Int,
    height: Int,
    weight: Int,
    tracking: Float = 0f,
    code: Boolean = false,
) = TextStyle(
    fontFamily = if (code) mono else sans,
    fontFeatureSettings = if (code) "'tnum', 'zero'" else "'cv05', 'cv11'",
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = height.sp,
    letterSpacing = tracking.sp,
)

val monoId = style(12, 16, 500, 0.2f, true)
val codeBlock = style(13, 20, 400, code = true)
val hulyTypography =
    Typography(
        headlineLarge = style(26, 32, 700, -0.5f),
        titleLarge = style(18, 24, 600, -0.3f),
        titleMedium = style(14, 20, 600, -0.1f),
        bodyLarge = style(15, 22, 400),
        bodyMedium = style(14, 20, 400),
        labelLarge = style(13, 18, 500),
        labelMedium = style(12, 16, 500, 0.1f),
    )
