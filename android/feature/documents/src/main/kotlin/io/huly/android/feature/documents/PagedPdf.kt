// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.documents

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.DeflaterOutputStream

private const val FONT_OBJECT = 3
private const val BYTE_MASK = 0xff
private const val SCALE = 2
private const val RGB = 3
private const val GREEN = 8
private const val RED = 16
private const val OFFSET_DIGITS = 10
private const val HEX = 16

// Use Android's text shaping for complex scripts. The PDF keeps one lossless page in memory
// at a time and pairs the rendered lines with copyable UTF-16 ActualText.
private class PagedPdf(
    private val output: OutputStream,
    private val width: Int,
    private val height: Int,
) {
    private var position = 0L
    private val offsets = mutableMapOf<Int, Long>()
    private val pages = mutableListOf<Int>()
    private val commands = StringBuilder()
    private var next = 4

    init {
        put("%PDF-1.7\n%\u00e2\u00e3\u00cf\u00d3\n")
        define(1, "<< /Type /Catalog /Pages 2 0 R >>")
        define(FONT_OBJECT, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
    }

    private fun put(text: String) = bytes(text.toByteArray(Charsets.ISO_8859_1))

    private fun bytes(array: ByteArray) {
        output.write(array)
        position += array.size
    }

    private fun define(
        number: Int,
        body: String,
    ) {
        offsets[number] = position
        put("$number 0 obj\n$body\nendobj\n")
    }

    private fun stream(
        properties: String,
        data: ByteArray,
    ) {
        offsets[next] = position
        put("${next++} 0 obj\n<< $properties /Length ${data.size} >>\nstream\n")
        bytes(data)
        put("\nendstream\nendobj\n")
    }

    fun render(draw: (Canvas) -> Unit) {
        val image = Bitmap.createBitmap(width * SCALE, height * SCALE, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(image)
            canvas.drawColor(Color.WHITE)
            canvas.scale(SCALE.toFloat(), SCALE.toFloat())
            draw(canvas)
            val size = "/Width ${image.width} /Height ${image.height}"
            val color = "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode"
            stream("/Type /XObject /Subtype /Image $size $color", compress(image))
            commands.append("q $width 0 0 $height 0 0 cm /PageImage Do Q\n")
        } finally {
            image.recycle()
        }
    }

    fun line(
        text: String,
        x: Int,
        y: Int,
    ) {
        val encoded =
            text
                .trimEnd()
                .toByteArray(Charsets.UTF_16BE)
                .joinToString("") { (it.toInt() and BYTE_MASK).toString(HEX).padStart(2, '0') }
        if (encoded.isNotEmpty()) {
            commands.append("/Span << /ActualText <FEFF$encoded> >> BDC\n")
            commands.append("BT /F1 12 Tf 3 Tr $x $y Td (.) Tj ET\nEMC\n")
        }
    }

    fun page() {
        val image = next - 1
        val contents = next
        stream("", commands.toString().toByteArray(Charsets.US_ASCII))
        commands.clear()
        pages.add(next)
        val resources = "<< /XObject << /PageImage $image 0 R >> /Font << /F1 $FONT_OBJECT 0 R >> >>"
        val box = "/MediaBox [0 0 $width $height]"
        define(next++, "<< /Type /Page /Parent 2 0 R $box /Contents $contents 0 R /Resources $resources >>")
    }

    fun finish() {
        val kids = pages.joinToString(" ") { "$it 0 R" }
        define(2, "<< /Type /Pages /Count ${pages.size} /Kids [$kids] >>")
        val xref = position
        put("xref\n0 $next\n0000000000 65535 f \n")
        for (i in 1 until next) put("${offsets.getValue(i).toString().padStart(OFFSET_DIGITS,'0')} 00000 n \n")
        put("trailer\n<< /Root 1 0 R /Size $next >>\nstartxref\n$xref\n%%EOF\n")
    }
}

private fun compress(image: Bitmap): ByteArray {
    val result = ByteArrayOutputStream()
    val pixels = IntArray(image.width)
    val row = ByteArray(image.width * RGB)
    DeflaterOutputStream(result).use { data ->
        repeat(image.height) { y ->
            image.getPixels(pixels, 0, image.width, 0, y, image.width, 1)
            var index = 0
            for (pixel in pixels) {
                row[index++] = (pixel ushr RED).toByte()
                row[index++] = (pixel ushr GREEN).toByte()
                row[index++] = pixel.toByte()
            }
            data.write(row)
        }
    }
    return result.toByteArray()
}

private const val WIDTH = 595
private const val HEIGHT = 842
private const val MARGIN = 36
private const val SIZE = 12f

internal fun writePdf(
    text: String,
    destination: OutputStream,
) {
    val style = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = SIZE }
    val layout =
        StaticLayout.Builder
            .obtain(text, 0, text.length, style, WIDTH - 2 * MARGIN)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .build()
    val pdf = PagedPdf(destination, WIDTH, HEIGHT)
    run {
        var line = 0
        while (line < layout.lineCount) {
            val top = layout.getLineTop(line)
            val bottom = top + HEIGHT - 2 * MARGIN
            val first = line++
            while (line < layout.lineCount && layout.getLineBottom(line) <= bottom) line++
            pdf.render { canvas ->
                canvas.translate(MARGIN.toFloat(), (MARGIN - top).toFloat())
                canvas.clipRect(0, layout.getLineTop(first), layout.width, layout.getLineBottom(line - 1))
                layout.draw(canvas)
            }
            for (i in first until line) {
                val raw = text.substring(layout.getLineStart(i), layout.getLineEnd(i))
                pdf.line(raw, MARGIN, HEIGHT - MARGIN - layout.getLineBaseline(i) + top)
            }
            pdf.page()
        }
    }
    pdf.finish()
}
