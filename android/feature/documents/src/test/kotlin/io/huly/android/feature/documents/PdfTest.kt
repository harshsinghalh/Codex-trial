// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.documents

import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.PDFRenderer
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfTest {
    @Test
    fun longDocumentOpensWithMultiplePages() {
        val file = File.createTempFile("huly-export", ".pdf")
        try {
            val document = (1..240).joinToString("\n") { "Row $it · नमस्ते · 計画" }
            file.outputStream().use { writePdf(document, it) }
            Loader.loadPDF(file).use { reader ->
                assertTrue(reader.numberOfPages >= 3)
                val last = reader.numberOfPages - 1
                assertTrue(reader.getPage(last).mediaBox.height > 0)
                assertTrue(hasVisibleContent(PDFRenderer(reader), last))
            }
        } finally {
            file.delete()
        }
    }

    // AWT is available in the host JVM, but not on Android's Kotlin boot classpath.
    private fun hasVisibleContent(
        renderer: PDFRenderer,
        page: Int,
    ): Boolean {
        val int = Int::class.javaPrimitiveType
        val image = renderer.javaClass.getMethod("renderImage", int).invoke(renderer, page)
        val width = image.javaClass.getMethod("getWidth").invoke(image) as Int
        val height = image.javaClass.getMethod("getHeight").invoke(image) as Int
        val pixel = image.javaClass.getMethod("getRGB", int, int)
        return (0 until height).any { y ->
            (0 until width).any { x -> (pixel.invoke(image, x, y) as Int) != -1 }
        }
    }
}
