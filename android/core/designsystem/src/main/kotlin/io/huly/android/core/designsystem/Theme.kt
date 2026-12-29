// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.designsystem

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

enum class Theme { Oled, Dark, Light, Dynamic }

enum class DensityMode(
    row: Int,
    margin: Int,
    padding: Int,
) {
    Comfortable(52, 16, 12),
    Compact(40, 12, 10),
    Accessible(64, 16, 12),
    ;

    val rowHeight = row.dp
    val marginSize = margin.dp
    val cardPadding = padding.dp
}

val LocalHulyDensityMode = compositionLocalOf { DensityMode.Comfortable }
val LocalReducedMotion = compositionLocalOf { false }
private const val ACCESSIBLE_SCALE = 1.3f

fun densityFor(
    fontScale: Float,
    compact: Boolean,
) = when {
    fontScale >= ACCESSIBLE_SCALE -> DensityMode.Accessible
    compact -> DensityMode.Compact
    else -> DensityMode.Comfortable
}

@Composable
private fun dynamicTokens(): HulyColors {
    val night = isSystemInDarkTheme()
    val base = if (night) dark else light
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return base
    val context = LocalContext.current
    val system = if (night) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    return base.copy(
        canvas = system.background,
        surface1 = system.surface,
        surface2 = system.surfaceContainer,
        surface3 = system.surfaceContainerHigh,
        surfaceGlass = system.surface.copy(alpha = 0.82f),
        textPrimary = system.onSurface,
        textSecondary = system.onSurfaceVariant,
        accentPrimary = system.primary,
        accentOnPrimary = system.onPrimary,
        accentSubtle = system.primaryContainer,
    )
}

@Composable
fun HulyTheme(
    theme: Theme = Theme.Oled,
    compact: Boolean = false,
    content: @Composable () -> Unit,
) {
    val palette =
        when (theme) {
            Theme.Oled -> oled
            Theme.Dark -> dark
            Theme.Light -> light
            Theme.Dynamic -> dynamicTokens()
        }
    val base = if (palette.isDark) darkColorScheme() else lightColorScheme()
    val scheme =
        with(palette) {
            val action = accentPrimary.legible(surface2)
            base.copy(
                primary = action,
                onPrimary = accentOnPrimary.legible(action),
                primaryContainer = accentSubtle,
                onPrimaryContainer = textPrimary,
                secondary = textSecondary.legible(surface2),
                background = canvas,
                onBackground = textPrimary,
                surface = surface1,
                onSurface = textPrimary,
                surfaceContainer = surface2,
                surfaceContainerHigh = surface3,
                surfaceVariant = surface2,
                onSurfaceVariant = textSecondary.legible(surface2),
                outline = textMuted,
                outlineVariant = borderStrong,
                error = statusCanceled.legible(surface1),
                onError = if (isDark) Color.Black else Color.White,
            )
        }
    val reduced =
        Settings.Global.getFloat(
            LocalContext.current.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    CompositionLocalProvider(
        LocalHulyColors provides palette,
        LocalReducedMotion provides reduced,
        LocalHulyDensityMode provides densityFor(LocalDensity.current.fontScale, compact),
    ) {
        MaterialTheme(colorScheme = scheme, typography = hulyTypography, content = content)
    }
}
