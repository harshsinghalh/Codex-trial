// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Process
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.UUID

private const val PIXELS = 64_000_000L
private const val INPUT = 16 * 1024 * 1024
private const val EDGE = 1536
private const val QUALITY = 90
private const val QUARTER = 90f
internal const val DESCRIPTION_LIMIT = 256

@Immutable
internal class EditorPhoto(
    bitmap: Bitmap,
    val transparent: Boolean,
) {
    val width = bitmap.width
    val height = bitmap.height
    val preview: () -> ImageBitmap
    val encode: (OutputStream) -> Boolean

    init {
        // Preview and upload share a frozen frame. Consumers cannot mutate or recycle its pixels.
        val frozen = if (bitmap.isMutable) requireNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false)) else bitmap
        val image = frozen.asImageBitmap()
        preview = { image }
        val format = if (transparent) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        encode = { frozen.compress(format, QUALITY, it) }
    }
}

internal suspend fun Context.readPhoto(uri: Uri): EditorPhoto =
    withContext(Dispatchers.IO) {
        require(uri.scheme == "content" && !uri.authority.isNullOrBlank())
        val flag = Intent.FLAG_GRANT_READ_URI_PERMISSION
        require(checkUriPermission(uri, Process.myPid(), Process.myUid(), flag) == PackageManager.PERMISSION_GRANTED)
        val bytes = requireNotNull(contentResolver.openInputStream(uri)).use { it.readPhotoBytes() }
        decodePhoto(bytes)
    }

internal suspend fun InputStream.readPhotoBytes(): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        currentCoroutineContext().ensureActive()
        val n = read(buf)
        if (n < 0) break
        require(n > 0 && out.size() + n <= INPUT)
        out.write(buf, 0, n)
    }
    require(out.size() > 0)
    return out.toByteArray()
}

internal fun sampleSize(
    width: Int,
    height: Int,
): Int {
    require(width > 0 && height > 0 && width.toLong() * height <= PIXELS)
    var sample = 1
    while (maxOf(width, height) > EDGE * sample) sample *= 2
    return sample
}

internal fun decodePhoto(bytes: ByteArray): EditorPhoto {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val type = options.outMimeType
    require(type in setOf("image/png", "image/jpeg", "image/webp"))
    options.inSampleSize = sampleSize(options.outWidth, options.outHeight)
    options.inJustDecodeBounds = false
    options.inPreferredConfig = Bitmap.Config.ARGB_8888
    val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
    require(maxOf(bitmap.width, bitmap.height) <= EDGE)
    val pixels = bitmap.oriented(bytes)
    return EditorPhoto(pixels, type != "image/jpeg" && pixels.hasAlpha())
}

private fun Bitmap.oriented(bytes: ByteArray): Bitmap {
    val exif = ExifInterface(bytes.inputStream())
    val matrix = Matrix()
    when (val code = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(QUARTER)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(QUARTER * 2)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-QUARTER)
        ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(if (code == ExifInterface.ORIENTATION_TRANSPOSE) QUARTER else -QUARTER)
            matrix.postScale(-1f, 1f)
        }
        else -> return this
    }
    val result = Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
    if (result !== this) recycle()
    return result
}

internal suspend fun EditorPhoto.send(
    cache: File,
    alt: String,
    upload: suspend (File, String) -> Unit,
): ResourceItem =
    withContext(Dispatchers.IO) {
        val label = alt.trim()
        require(label.isNotBlank() && label.length <= DESCRIPTION_LIMIT && label.none(Char::isISOControl))
        val key = UUID.randomUUID().toString()
        val directory = Files.createTempDirectory(cache.toPath(), "editor-").toFile()
        val file = File(directory, key)
        try {
            file.outputStream().use { check(encode(it)) }
            currentCoroutineContext().ensureActive()
            upload(file, if (transparent) "image/png" else "image/jpeg")
            currentCoroutineContext().ensureActive()
            ResourceItem(key, "image", label, null, key)
        } finally {
            file.delete()
            directory.delete()
        }
    }
