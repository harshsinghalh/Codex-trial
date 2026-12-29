// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.documents

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PlatformPdfTest {
    @Test
    fun longDocumentOpensWithMultiplePages() {
        val file = File.createTempFile("huly-export", ".pdf")
        try {
            val document = (1..240).joinToString("\n") { "Row $it · नमस्ते · 計画" }
            file.outputStream().use { writePdf(document, it) }
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            PdfRenderer(descriptor).use { reader ->
                assertTrue(reader.pageCount >= 3)
                reader.openPage(reader.pageCount - 1).use { page -> assertTrue(page.height > 0) }
            }
        } finally {
            file.delete()
        }
    }
}
