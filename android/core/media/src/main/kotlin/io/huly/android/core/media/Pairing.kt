// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.io.IOException
import java.net.URI

private const val MAXIMUM_SIDE = 2048
private const val MAXIMUM_LENGTH = 2048

fun pairingAddress(raw: String): String {
    val text = raw.trim()
    require(text.length in 1..MAXIMUM_LENGTH)
    val address = URI.create(text)
    require(address.scheme == "https" && !address.host.isNullOrBlank())
    require(address.rawUserInfo == null && address.query == null && address.fragment == null)
    require(address.port == -1 || address.port in 1..UShort.MAX_VALUE.toInt())
    require(address.path.split('/').none { it == ".." || it == "." })
    return address.toASCIIString().trimEnd('/') + "/"
}

internal fun decodePixels(
    pixels: IntArray,
    width: Int,
    height: Int,
): String {
    require(width in 1..MAXIMUM_SIDE && height in 1..MAXIMUM_SIDE && width * height == pixels.size)
    val buffer = RGBLuminanceSource(width, height, pixels)
    val code = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(buffer)), mapOf(DecodeHintType.TRY_HARDER to true))
    return pairingAddress(code.text)
}

fun Bitmap.pairingServer(): String {
    require(width in 1..MAXIMUM_SIDE && height in 1..MAXIMUM_SIDE)
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    return decodePixels(pixels, width, height)
}

fun ContentResolver.pairingServer(uri: Uri): String {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val config = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, config) }
    require(config.outWidth > 0 && config.outHeight > 0)
    config.inJustDecodeBounds = false
    while (maxOf(config.outWidth, config.outHeight) / config.inSampleSize.coerceAtLeast(1) > MAXIMUM_SIDE) {
        config.inSampleSize = config.inSampleSize.coerceAtLeast(1) * 2
    }
    val image =
        openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, config) }
            ?: throw IOException("Unreadable image")
    return try {
        image.pairingServer()
    } finally {
        image.recycle()
    }
}
