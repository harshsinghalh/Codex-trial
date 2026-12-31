package io.openworkspace.android.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import io.openworkspace.android.*
import io.openworkspace.android.R

val Ink = Color(0xff121729)
val Sun = Color(0xffeff47e)
val LocalLook = staticCompositionLocalOf { Look() }
val Serif = FontFamily(Font(R.font.dmserifdisplay))
val Mono = FontFamily(Font(R.font.jetbrainsmono))
val Dots = FontFamily(Font(R.font.doto))
val Body = FontFamily(Font(R.font.plusjakartasans))
val shape = RoundedCornerShape(24.dp)

val Look.color get() = Color(accent or 0xff000000.toInt())
val Color.readable get() = if (luminance() > .179f) Color.Black else Color.White

@Composable fun WorkspaceTheme(look: Look, scene: Boolean = false, content: @Composable () -> Unit) {
    val dark = look.sky != Sky.Light
    val tint = if (dark)Color(0xffe9ecff) else Ink
    val surface = if (!dark) {
        Color.White
    } else if (look.sky == Sky.Black) {
        Color(0xff121212)
    } else {
        Color(0xff20263d)
    }
    val palette = if (dark) {
        darkColorScheme(
            primary = if (look.color.luminance() < .4f) lerp(look.color, Color.White, .64f) else look.color,
            onPrimary = Ink,
            surface = surface,
            onSurface = if (look.contrast)Color.White else tint,
            surfaceContainerHigh = surface,
            onSurfaceVariant = if (look.contrast)Color.White else Color(0xffc6cce4),
            outline = Color(0xff959db2)
        )
    } else {
        lightColorScheme(
            primary = if (look.accent == Accent.Citron.rgb) Color(0xff243a7b) else lerp(look.color, Ink, .66f),
            onPrimary = Color.White,
            surface = surface,
            onSurface = if (look.contrast)Color.Black else tint,
            surfaceContainerHigh = surface,
            onSurfaceVariant = if (look.contrast)Color.Black else Color(0xff424b61),
            outline = Color(0xff737e97)
        )
    }
    val body = if (look.system)FontFamily.SansSerif else Body
    fun style(size: Int, bold: Boolean = false) = TextStyle(
        fontFamily = body,
        fontSize = size.sp,
        lineHeight = (size * 1.42).sp,
        fontWeight = if (bold)FontWeight.Bold else FontWeight.Normal
    )
    val type = Typography(
        bodyLarge = style(16), bodyMedium = style(14), bodySmall = style(12), titleMedium = style(16, true),
        titleSmall = style(14, true), titleLarge = style(21, true), labelLarge = style(14, true), labelMedium = style(13, true),
        headlineLarge = style(34).copy(fontFamily = if (look.system)body else Serif, lineHeight = 38.sp)
    )
    CompositionLocalProvider(LocalLook provides look, LocalContentColor provides palette.onSurface) {
        MaterialTheme(colorScheme = palette, typography = type) {
            Box(
                Modifier.fillMaxSize().drawBehind {
                    if (look.sky == Sky.Black) {
                        drawRect(Color.Black)
                    } else {
                        drawRect(
                            Brush.verticalGradient(
                                if (dark) {
                                    listOf(Color(0xff11192e), Color(0xff070913))
                                } else {
                                    listOf(Color(0xffaac6ea), Color(0xffdbe5fb), Color(0xffb2c8eb))
                                }
                            )
                        )
                        if (!look.solid) {
                            fun glow(color: Color, x: Float, y: Float, r: Float) = drawRect(
                                Brush.radialGradient(
                                    listOf(color, color.copy(alpha = 0f)),
                                    Offset(size.width * x, size.height * y),
                                    size.minDimension * r
                                )
                            )
                            glow(if (dark)Color(0xff353263)else Color(0xfff7dff3), .85f, .32f, .89f)
                            glow(if (dark)Color(0xff0e4852)else Color(0xffb4f4fd), -.12f, .68f, .93f)
                            glow(if (dark)Color(0xff28213d)else Color(0xffeee1ff), .82f, .95f, .88f)
                        }
                    }
                }.safeDrawingPadding().imePadding()
            ) {
                if (scene) SeasonLayer(Modifier.matchParentSize())
                content()
            }
        }
    }
}

@Composable fun Panel(modifier: Modifier = Modifier, pad: Int = 18, onTap: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(look.corners.dp)
    val alpha = if (look.solid || look.finish == Finish.Solid || look.sky == Sky.Black) {
        1f
    } else if (look.sky == Sky.Light) {
        .73f
    } else {
        .78f
    }
    val line = when {
        look.contrast -> LocalContentColor.current
        look.finish == Finish.Outlined -> MaterialTheme.colorScheme.primary.copy(.62f)
        else -> Color.White.copy(if (look.sky == Sky.Light) .91f else .23f)
    }
    Column(
        modifier.shadow(if (look.sky == Sky.Light && look.finish == Finish.Frosted)3.dp else 0.dp, shape, ambientColor = Color(0x30425995), spotColor = Color(0x44425995))
            .clip(shape).background(MaterialTheme.colorScheme.surface.copy(alpha)).border(1.dp, line, shape)
            .then(if (onTap != null)Modifier.clickable(onClick = onTap, role = Role.Button)else Modifier).padding(pad.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
}

@Composable fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val motion = LocalLook.current.motion
    val value by animateFloatAsState(
        if (down && motion != Motion.Calm).96f else 1f,
        spring(dampingRatio = listOf(1f, 1f, .64f, .46f)[motion.ordinal], stiffness = 560f),
        label = "Press"
    )
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).scale(value),
        interactionSource = source,
        colors = ButtonDefaults.buttonColors(
            containerColor = LocalLook.current.color,
            contentColor = LocalLook.current.color.readable,
            disabledContainerColor = LocalLook.current.color.copy(alpha = .64f),
            disabledContentColor = LocalLook.current.color.readable.copy(alpha = .75f)
        )
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        if (label == "Check workspace" || label == "Sign in with browser") {
            Spacer(Modifier.width(12.dp))
            Glyph("Next", Modifier.size(20.dp))
        }
    }
}

@Composable fun Mark() {
    val black = LocalLook.current.sky == Sky.Black
    Canvas(Modifier.size(78.dp)) {
        val u = size.width / 80f
        for (i in 2 downTo 0) {
            val y = (24 + 13 * i) * u
            val path = Path().apply {
                moveTo(35 * u, y - 18 * u)
                quadraticTo(40 * u, y - 21 * u, 45 * u, y - 18 * u)
                lineTo(73 * u, y - 4 * u)
                quadraticTo(81 * u, y, 73 * u, y + 4 * u)
                lineTo(45 * u, y + 18 * u)
                quadraticTo(40 * u, y + 21 * u, 35 * u, y + 18 * u)
                lineTo(7 * u, y + 4 * u)
                quadraticTo(-1 * u, y, 7 * u, y - 4 * u)
                close()
            }
            val tones = if (black) {
                listOf(listOf(Color.White, Color.LightGray), listOf(Color.Gray, Color.DarkGray), listOf(Color.DarkGray, Color.Black))
            } else {
                listOf(
                    listOf(Color(0xfff4ffaf), Color(0xffe8ef78)),
                    listOf(Color(0xffdff3ff), Color(0xff87baef)),
                    listOf(Color(0xff485098), Color(0xff111637))
                )
            }
            drawPath(path, Brush.linearGradient(tones[i]))
            drawPath(path, Color.White, style = Stroke(1.65f * u))
        }
        drawLine(Ink, Offset(27 * u, 25 * u), Offset(40 * u, 19 * u), 2.4f * u, StrokeCap.Round)
        drawLine(Ink, Offset(40 * u, 19 * u), Offset(53 * u, 25 * u), 2.4f * u, StrokeCap.Round)
    }
}

@Composable fun Glyph(name: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    Canvas(modifier.size(23.dp)) {
        val u = size.width / 24
        fun p(a: Int, b: Int) = Offset(a * u, b * u)
        val stroke = Stroke(1.8f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun l(a: Int, b: Int, c: Int, d: Int) = drawLine(color, p(a, b), p(c, d), stroke.width, StrokeCap.Round)
        fun ring(a: Int, b: Int, r: Int) = drawCircle(color, r * u, p(a, b), style = stroke)
        fun box(x: Int, y: Int, w: Int, h: Int) = drawRoundRect(color, p(x, y), Size(w * u, h * u), CornerRadius(2 * u), style = stroke)
        when (name) {
            "Server" -> {
                box(2, 3, 20, 8)
                box(2, 13, 20, 8)
                l(6, 7, 7, 7)
                l(6, 17, 7, 17)
            }
            "Next" -> {
                l(3, 12, 21, 12)
                l(21, 12, 14, 5)
                l(21, 12, 14, 19)
            }
            "Settings" -> {
                l(3, 7, 7, 7)
                ring(10, 7, 3)
                l(13, 7, 21, 7)
                l(3, 17, 11, 17)
                ring(14, 17, 3)
                l(17, 17, 21, 17)
            }
            "Night" -> {
                val path = Path().apply {
                    moveTo(10 * u, 3 * u)
                    cubicTo(-4 * u, 7 * u, 5 * u, 27 * u, 18 * u, 19 * u)
                    lineTo(21 * u, 15 * u)
                    cubicTo(12 * u, 18 * u, 6 * u, 10 * u, 10 * u, 3 * u)
                    close()
                }
                drawPath(path, color, style = stroke)
            }
            "Light" -> {
                ring(12, 12, 5)
                repeat(8) { rotate(it * 45f) { l(12, 2, 12, 4) } }
            }
            "Back" -> {
                l(4, 12, 21, 12)
                l(4, 12, 11, 5)
                l(4, 12, 11, 19)
            }
            "Home" -> {
                l(2, 11, 12, 3)
                l(12, 3, 22, 11)
                l(5, 9, 5, 20)
                l(5, 20, 19, 20)
                l(19, 20, 19, 9)
                l(12, 20, 12, 14)
            }
            "Drive" -> {
                box(2, 7, 20, 13)
                l(3, 7, 3, 4)
                l(3, 4, 10, 4)
                l(10, 4, 13, 7)
            }
            "Tasks", "Check" -> {
                ring(12, 12, 9)
                l(8, 12, 11, 15)
                l(11, 15, 16, 9)
            }
            "Chat", "Messages" -> {
                box(3, 4, 18, 14)
                l(5, 18, 5, 21)
                l(5, 21, 10, 18)
                l(8, 9, 16, 9)
                l(8, 13, 13, 13)
            }
            "Apps" -> {
                for (x in listOf(3, 14))for (y in listOf(3, 14))box(x, y, 7, 7)
            }
            "Lock" -> {
                box(5, 10, 14, 11)
                drawArc(color, 180f, 180f, false, p(8, 3), Size(8 * u, 11 * u), style = stroke)
                l(12, 14, 12, 17)
            }
            "Inbox" -> {
                drawArc(color, 180f, 180f, false, p(5, 4), Size(14 * u, 14 * u), style = stroke)
                l(5, 11, 3, 17)
                l(19, 11, 21, 17)
                l(3, 17, 21, 17)
                l(10, 21, 14, 21)
            }
            "Refresh" -> {
                drawArc(color, -40f, 292f, false, p(4, 4), Size(16 * u, 16 * u), style = stroke)
                l(18, 8, 21, 8)
                l(21, 8, 21, 3)
            }
            "Search" -> {
                ring(10, 10, 7)
                l(15, 15, 21, 21)
            }
            "Calendar" -> {
                box(3, 5, 18, 16)
                l(3, 10, 21, 10)
                l(8, 3, 8, 7)
                l(16, 3, 16, 7)
            }
            "People" -> {
                ring(12, 8, 4)
                drawArc(color, 180f, 180f, false, p(4, 15), Size(16 * u, 12 * u), style = stroke)
            }
            "Mail" -> {
                box(2, 5, 20, 14)
                l(2, 6, 12, 13)
                l(12, 13, 22, 6)
            }
            "Projects" -> {
                box(3, 3, 18, 18)
                l(8, 7, 8, 16)
                l(12, 7, 12, 12)
                l(16, 7, 16, 14)
            }
            "Meetings" -> {
                box(2, 6, 13, 12)
                l(15, 10, 21, 7)
                l(21, 7, 21, 17)
                l(21, 17, 15, 14)
            }
            "Sites" -> {
                ring(12, 12, 9)
                l(3, 12, 21, 12)
                drawOval(color, p(8, 3), Size(8 * u, 18 * u), style = stroke)
            }
            "Flows" -> {
                ring(6, 5, 3)
                ring(18, 19, 3)
                l(6, 8, 6, 12)
                l(6, 12, 18, 12)
                l(18, 12, 18, 16)
            }
            "Approvals" -> {
                box(4, 3, 16, 18)
                l(8, 12, 11, 15)
                l(11, 15, 16, 9)
            }
            else -> {
                box(4, 2, 16, 20)
                l(8, 8, 16, 8)
                l(8, 12, 16, 12)
                l(8, 16, 13, 16)
            }
        }
    }
}

@Composable fun Tool(name: String, description: String = name, clicked: () -> Unit) {
    IconButton(onClick = clicked, modifier = Modifier.semantics { contentDescription = description }) { Glyph(name) }
}

@Composable fun Badge(name: String, index: Int) {
    val tint = listOf(Color(0xffced9ff), Sun, Color(0xffbdeedc), Color(0xfffcd3de), Color(0xffccedf9), Color(0xffe3d6ff))
    Box(Modifier.size(42.dp).background(tint[index % tint.size], RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
        Glyph(name, color = Ink)
    }
}
