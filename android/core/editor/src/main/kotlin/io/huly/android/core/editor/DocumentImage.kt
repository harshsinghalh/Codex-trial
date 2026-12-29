// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.huly.android.core.enginebridge.WorkspaceData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SIDE = 2048

@Composable
fun DocumentImage(
    key: String,
    label: String,
    data: WorkspaceData,
) {
    val image by produceState<ImageBitmap?>(null, key, data) {
        value =
            runCatching {
                val bytes = data.image(key)
                withContext(Dispatchers.Default) { sampled(bytes) }
            }.getOrNull()
    }
    val ready = image
    if (ready == null) {
        Text(label.ifBlank { "Image unavailable" })
    } else {
        Image(ready, label.ifBlank { "Document image" }, Modifier.fillMaxWidth())
    }
}

private fun sampled(bytes: ByteArray): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > SIDE) options.inSampleSize *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}
