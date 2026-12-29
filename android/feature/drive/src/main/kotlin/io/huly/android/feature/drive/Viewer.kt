// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.MediaItem
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import io.huly.android.core.designsystem.monoId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

private const val MAX_EDGE = 1900f
private const val MAX_ZOOM = 6f
private const val TEXT_LIMIT = 128 * 1024

internal enum class Viewer { Image, Pdf, Media, Text, Unsupported }

internal fun viewer(type: String): Viewer =
    when {
        type.startsWith("image/") -> Viewer.Image
        type == "application/pdf" -> Viewer.Pdf
        type.startsWith("video/") || type.startsWith("audio/") -> Viewer.Media
        type.startsWith(
            "text/",
        ) || type in setOf("application/json", "application/xml", "application/javascript") -> Viewer.Text
        else -> Viewer.Unsupported
    }

@Composable
internal fun ViewerDialog(
    title: String,
    type: String,
    path: String,
    close: () -> Unit,
) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), maxLines = 2)
                    TextButton(onClick = close) { Text("Close") }
                }
                when (viewer(type)) {
                    Viewer.Image ->
                        Zoom { modifier ->
                            AsyncImage(model = File(path), contentDescription = title, modifier = modifier)
                        }
                    Viewer.Pdf -> PdfViewer(path, title)
                    Viewer.Media -> Player(path, type)
                    Viewer.Text -> CodeViewer(path)
                    Viewer.Unsupported -> Text("Save a copy to open with another app.")
                }
            }
        }
    }
}

@Composable
private fun Zoom(content: @Composable (Modifier) -> Unit) {
    var scale by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val transform =
        rememberTransformableState { zoom, delta, _ ->
            scale = (scale * zoom).coerceIn(1f, MAX_ZOOM)
            pan = if (scale == 1f) Offset.Zero else pan + delta
        }
    Box(Modifier.fillMaxSize().clipToBounds().transformable(transform)) {
        content(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                val x = size.width * (scale - 1) / 2
                val y = size.height * (scale - 1) / 2
                translationX = pan.x.coerceIn(-x, x)
                translationY = pan.y.coerceIn(-y, y)
            },
        )
    }
}

@androidx.compose.runtime.Immutable
private data class PageImage(
    val count: Int,
    val bitmap: ImageBitmap,
)

private fun render(
    path: String,
    index: Int,
): PageImage {
    val handle = ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
    return handle.use {
        PdfRenderer(handle).use { renderer ->
            renderer.openPage(index).use { page ->
                val factor = MAX_EDGE / max(page.width, page.height)
                val width = (page.width * factor).roundToInt().coerceAtLeast(1)
                val height = (page.height * factor).roundToInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                PageImage(renderer.pageCount, bmp.asImageBitmap())
            }
        }
    }
}

@Composable
private fun PdfViewer(
    path: String,
    title: String,
) {
    var index by remember(path) { mutableStateOf(0) }
    var page by remember(path, index) { mutableStateOf<PageImage?>(null) }
    var error by remember(path, index) { mutableStateOf(false) }
    LaunchedEffect(path, index) {
        flow { emit(render(path, index)) }.flowOn(Dispatchers.IO).catch { error = true }.collect { page = it }
    }
    if (error) Text("The PDF could not be opened.")
    page?.let { current ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = index > 0, onClick = { index-- }) { Text("Previous") }
            Text("${index + 1} / ${current.count}")
            TextButton(enabled = index + 1 < current.count, onClick = { index++ }) { Text("Next") }
        }
        Zoom { modifier -> Image(current.bitmap, title, modifier) }
    }
}

@Composable
private fun Player(
    path: String,
    type: String,
) {
    val context = LocalContext.current.applicationContext
    val player =
        remember(path) {
            ExoPlayer
                .Builder(
                    context,
                ).setMediaSourceFactory(ProgressiveMediaSource.Factory(FileDataSource.Factory()))
                .build()
                .apply {
                    val uri = Uri.fromFile(File(path))
                    setMediaItem(
                        MediaItem
                            .Builder()
                            .setUri(uri)
                            .setMimeType(type)
                            .build(),
                    )
                    prepare()
                }
        }
    LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(factory = { PlayerView(it) }, modifier = Modifier.fillMaxSize(), update = { it.player = player })
}

private val words =
    Regex("""\b(class|fun|val|var|const|let|import|def|fn|return|true|false|null|if|else|for|while|in|struct|enum)\b""")

@Composable
private fun CodeViewer(path: String) {
    val accent = MaterialTheme.colorScheme.primary
    var text by remember(path) { mutableStateOf("") }
    LaunchedEffect(path) {
        flow {
            emit(readCode(path))
        }.flowOn(Dispatchers.IO).catch { emit("Could not read the file.") }.collect { text = it }
    }
    val code =
        remember(text, accent) {
            buildAnnotatedString {
                append(text)
                words.findAll(text).forEach { addStyle(SpanStyle(color = accent), it.range.first, it.range.last + 1) }
            }
        }
    SelectionContainer {
        Text(
            code,
            style = monoId,
            modifier = Modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()),
        )
    }
}

internal fun readCode(path: String): String {
    val bytes =
        File(path).inputStream().use { source ->
            val buffer = ByteArray(TEXT_LIMIT + 1)
            var size = 0
            while (size < buffer.size) {
                val count = source.read(buffer, size, buffer.size - size)
                if (count <= 0) break
                size += count
            }
            buffer.copyOf(size)
        }
    val body = String(bytes, 0, minOf(bytes.size, TEXT_LIMIT), Charsets.UTF_8)
    return if (bytes.size > TEXT_LIMIT) body + "\n… First 128 KiB shown" else body
}
