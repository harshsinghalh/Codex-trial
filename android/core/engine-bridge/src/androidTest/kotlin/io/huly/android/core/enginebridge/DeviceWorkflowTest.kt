// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.huly.android.nativebridge.Engine
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom

@RunWith(AndroidJUnit4::class)
class DeviceWorkflowTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun retryTimeReportAcrossNativeReopenAndAcknowledgement() {
        AndroidTrust.load(context)
        val directory = File(context.cacheDir, documentId())
        check(directory.mkdir())
        val secret = ByteArray(32).also(SecureRandom()::nextBytes)
        val file = File(directory, "reports").absolutePath

        fun open() = Engine.open(file, "https://front.invalid/", "test", "workspace", secret)
        val issue = Record("issue", "tracker:class:Issue", "", """{"space":"project"}""")
        val frozen = Submission(documentId(), "social", System.currentTimeMillis())
        val report = issue.timeReport(0.25, "Review", "employee", submission = frozen)
        val envelope = report.envelope("social")
        try {
            open().use { assertEquals(listOf(report.id), it.apply(envelope, true)) }
            open().use { db ->
                assertTrue(db.apply(report.envelope("social"), true).isEmpty())
                assertEquals(frozen.transactionId, JSONObject(requireNotNull(db.pending())).getString("_id"))
                db.finish(frozen.transactionId, true)
            }
            open().use { db ->
                assertTrue(db.apply(envelope, true).isEmpty())
                assertNull(db.pending())
                val persisted = records(db.query(report.type, """{"attachedTo":"issue"}""", "{}")).single()
                assertEquals(report.id, persisted.id)
                assertEquals("reports", persisted.attr("collection"))
                assertEquals(0.25, JSONObject(persisted.json).getDouble("value"), 0.0)
            }
        } finally {
            secret.fill(0)
            directory.deleteRecursively()
        }
    }

    @Test fun nativePdfOpensAndTemporaryFileIsRemoved() {
        val content = ByteArrayOutputStream()
        val writer = PdfDocument()
        try {
            val page = writer.startPage(PdfDocument.PageInfo.Builder(320, 480, 1).create())
            page.canvas.drawColor(Color.WHITE)
            writer.finishPage(page)
            writer.writeTo(content)
        } finally {
            writer.close()
        }
        val data =
            JSONObject()
                .put("attachedTo", "candidate")
                .put("attachedToClass", "contact:class:Person")
                .put("collection", "attachments")
                .put("type", "application/pdf")
                .put("file", "resume")
                .put("size", content.size())
        val record = Record("attachment", "attachment:class:Attachment", "", data.toString())
        lateinit var opened: File
        runBlocking {
            stagePdf(record, "candidate", context.cacheDir, { key, file, size ->
                assertEquals("resume", key)
                file.outputStream().use { content.writeTo(it) }
                size
            }) { path ->
                opened = File(path)
                val handle = ParcelFileDescriptor.open(opened, ParcelFileDescriptor.MODE_READ_ONLY)
                PdfRenderer(handle).use { pdf ->
                    assertEquals(1, pdf.pageCount)
                    pdf.openPage(0).use { assertEquals(320, it.width) }
                }
            }
        }
        assertFalse(opened.exists())
    }
}
