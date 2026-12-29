// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.media

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PairingTest {
    @Test
    fun decodeSelfHostedSubpath() {
        val size = 320
        val url = "https://workspace.invalid:9000/front"
        val qr = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size) { if (qr[it % size, it / size]) 0 else -1 }
        assertEquals("$url/", decodePixels(pixels, size, size))
    }

    @Test
    fun rejectEmbeddedCredentialsAndOverriddenTrust() {
        val urls =
            listOf(
                "file:///tmp/a",
                "http://host",
                "https://fake@host",
                "https://host?token=secret",
                "https://host#ca",
                "https://host/%2e%2e",
                "https://host:99999",
            )
        urls.forEach { assertThrows(IllegalArgumentException::class.java) { pairingAddress(it) } }
    }
}
