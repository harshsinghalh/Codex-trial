// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.LocalHulyColors

@Composable
internal fun AccessFrame(
    hinge: Rect?,
    help: Int,
    content: @Composable (Boolean) -> Unit,
) {
    if (hinge == null) {
        AccountPanes(null, help, content)
    } else {
        // Posture reports window coordinates. The app insets this content for system bars and the keyboard.
        var origin by remember { mutableStateOf(Offset.Zero) }
        Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
            AccountPanes(hinge.translate(-origin), help, content)
        }
    }
}

@Composable
private fun AccountPanes(
    hinge: Rect?,
    help: Int,
    content: @Composable (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val fold = hinge?.takeIf { it.height > it.width }
        val start = density.startWidth(fold, rtl, maxWidth)
        val gap = with(density) { fold?.width?.toDp() ?: 0.dp }
        val end = maxWidth - start - gap
        val split = (hinge == null || fold != null) && canSplit(start, end, fold)
        if (split) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(start.value), contentAlignment = Alignment.Center) { Welcome(help) }
                if (gap > 0.dp) Box(Modifier.size(gap))
                Box(Modifier.weight(end.value), contentAlignment = Alignment.Center) {
                    SignInPanel { content(false) }
                }
            }
        } else {
            val usable = density.usablePane(hinge, maxWidth, maxHeight)
            Box(usable.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = 540.dp).fillMaxWidth()) { content(true) }
            }
        }
    }
}

private fun Density.startWidth(
    fold: Rect?,
    rtl: Boolean,
    width: Dp,
): Dp =
    when {
        fold == null -> width / 2
        rtl -> width - fold.right.toDp()
        else -> fold.left.toDp()
    }

private fun canSplit(
    start: Dp,
    end: Dp,
    fold: Rect?,
): Boolean = start >= 320.dp && end >= 320.dp && (fold != null || start + end >= 840.dp)

private fun Density.usablePane(
    hinge: Rect?,
    width: Dp,
    height: Dp,
): Modifier {
    if (hinge == null) return Modifier
    return if (hinge.height > hinge.width) {
        val left = hinge.left.toDp().coerceIn(0.dp, width)
        val right = hinge.right.toDp().coerceIn(0.dp, width)
        if (left > width - right) {
            Modifier.absolutePadding(right = width - left)
        } else {
            Modifier.absolutePadding(left = right)
        }
    } else {
        val top = hinge.top.toDp().coerceIn(0.dp, height)
        val bottom = hinge.bottom.toDp().coerceIn(0.dp, height)
        if (top >= height - bottom) Modifier.padding(bottom = height - top) else Modifier.padding(top = bottom)
    }
}

@Composable
private fun SignInPanel(content: @Composable () -> Unit) {
    val colors = LocalHulyColors.current
    Surface(
        modifier =
            Modifier
                .widthIn(max = 540.dp)
                .padding(20.dp)
                .fillMaxWidth()
                .heightIn(max = 720.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surface1,
        border = BorderStroke(0.5.dp, colors.borderHairline),
        content = content,
    )
}

@Composable
private fun Welcome(help: Int) {
    Column(
        Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Brand()
        Text(
            stringResource(help),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun Brand() {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val background = LocalHulyColors.current.accentPrimary
        Image(
            painterResource(R.drawable.auth_mark),
            contentDescription = null,
            modifier = Modifier.size(40.dp).background(background, MaterialTheme.shapes.medium).padding(6.dp),
        )
        Text("Huly", style = MaterialTheme.typography.headlineLarge)
    }
}

// Resolve punctuation without inserting direction markers into a copied URL.
@Composable
internal fun TextStyle.addressStyle(): TextStyle =
    copy(
        textDirection = TextDirection.ContentOrLtr,
        textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
    )

private val actionSize = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)

@Composable
internal fun AccountLink(
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    TextButton(onClick = onClick, enabled = enabled, modifier = actionSize, content = content)
}

@Composable
internal fun AccountButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.then(actionSize), content = content)
}
