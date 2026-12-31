package io.openworkspace.android.ui

import android.animation.ValueAnimator
import android.content.*
import android.os.PowerManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.openworkspace.android.*
import kotlinx.coroutines.delay
import kotlin.math.*
import kotlin.random.Random

@Composable internal fun activeLook(raw: Look): Look {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    var saver by remember { mutableStateOf(power?.isPowerSaveMode == true) }
    var motion by remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                saver = power?.isPowerSaveMode == true
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            saver = power?.isPowerSaveMode == true
            motion = ValueAnimator.areAnimatorsEnabled()
        }
    }
    return raw.effective(isSystemInDarkTheme(), saver, motion)
}

private class Seed(r: Random) {
    val x = r.nextFloat()
    val y = r.nextFloat()
    val depth = .43f + r.nextFloat() * .74f
    val phase = r.nextFloat() * 6.28f
    val wind = r.nextFloat() * .8f + .5f
}

@Composable internal fun SeasonLayer(modifier: Modifier) {
    val look = LocalLook.current
    val mode = look.season
    if (mode == Season.Off) return
    val dark = look.sky != Sky.Light
    val seeds = remember { val r = Random(219); List(36) { Seed(r) } }
    val petal = remember {
        Path().apply {
            moveTo(0f, 0f)
            cubicTo(-.88f, -.6f, -.66f, -1.72f, -.18f, -1.78f)
            lineTo(.02f, -1.51f)
            lineTo(.23f, -1.78f)
            cubicTo(.8f, -1.55f, .72f, -.59f, 0f, 0f)
            close()
        }
    }
    val pink = remember(dark) {
        Brush.linearGradient(
            if (dark) listOf(Color(0xfff376af), Color(0xffffd8ec)) else listOf(Color(0xffcf477c), Color(0xffffaaca)),
            Offset.Zero, Offset(0f, -1.8f)
        )
    }
    val owner = LocalLifecycleOwner.current
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(owner, look.motion, look.tempo) {
        if (look.motion == Motion.Calm) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = withFrameNanos { it }
            while (true) {
                delay(42)
                val now = withFrameNanos { it }
                time.floatValue += ((now - last) / 1e9f).coerceIn(0f,.12f) * look.tempo.factor
                last = now
            }
        }
    }
    Canvas(modifier.graphicsLayer()) {
        val t = time.floatValue
        val edge = 20.dp.toPx()
        val w = size.width + 2 * edge
        val h = size.height + 2 * edge
        for (i in 0 until look.density) {
            val s = seeds[i]
            val phase = t * s.wind + s.phase
            val x = ((s.x * w + w + sin(phase * .61f) * edge + t * s.depth * 5.dp.toPx()) % w) - edge
            val y = ((s.y * h + t * s.depth * 21.dp.toPx()) % h) - edge
            val r = s.depth * 6.4.dp.toPx()
            when (mode) {
                Season.Sakura -> {
                    val blossom = i % 8 == 0
                    withTransform({
                        translate(x, y)
                        rotate(phase * 38f, Offset.Zero)
                        scale(if (blossom) r else r * (.72f + .28f * cos(phase)), r, Offset.Zero)
                    }) {
                        repeat(if (blossom) 5 else 1) {
                            drawPath(petal, pink, alpha = .43f + .32f * s.depth)
                            if (blossom) drawContext.transform.rotate(72f, Offset.Zero)
                        }
                        if (blossom) drawCircle(Color(0xffffda7f), .26f, Offset.Zero)
                    }
                }
                Season.Snow -> {
                    drawCircle(Color.White.copy(.24f), r * .8f, Offset(x,y))
                    drawCircle(Color.White.copy(.84f), r * .44f, Offset(x,y))
                }
                Season.Stars -> {
                    val center = Offset(size.width * s.x, size.height * s.y)
                    val ray = r * (.72f + .26f * sin(phase * 1.36f))
                    val color = (if (dark) Color(0xffffefbf) else Color(0xff7764cb)).copy(.68f)
                    drawLine(color, center - Offset(ray,0f), center + Offset(ray,0f), 1.dp.toPx(), StrokeCap.Round)
                    drawLine(color, center - Offset(0f,ray), center + Offset(0f,ray), 1.dp.toPx(), StrokeCap.Round)
                    drawCircle(color, ray * .34f, center)
                }
                Season.Off -> Unit
            }
        }
    }
}
