// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PdfAttachmentTest {
    @get:Rule val cache = TemporaryFolder()
    private val content = "%PDF-1.7\n".toByteArray()
    private val metadata =
        JSONObject()
            .put("file", "blob")
            .put("type", "application/pdf")
            .put("attachedTo", "candidate")
            .put("attachedToClass", "contact:class:Person")
            .put("size", content.size)
            .put("collection", "attachments")

    private fun record() = Record("attachment", "attachment:class:Attachment", "../../resume.pdf", metadata.toString())

    @Test fun ignoresOtherPeopleWrongCollectionsMissingBlobsAndNonPdfFiles() {
        assertTrue(record().isCandidatePdf("candidate"))
        assertFalse(record().isCandidatePdf("other"))
        assertFalse(record().copy(type = "drive:class:File").isCandidatePdf("candidate"))
        for (field in listOf("attachedToClass", "file", "size", "collection", "type")) {
            val previous = metadata.remove(field)
            assertFalse(record().isCandidatePdf("candidate"))
            metadata.put(field, previous)
        }
    }

    @Test fun privateRandomPathIsDeletedWhenViewerCloses() =
        runBlocking {
            var path = ""
            val old = File(cache.newFolder("candidate-pdf"), "abandoned.partial")
            old.writeText("interrupted")
            stagePdf(record(), "candidate", cache.root, { key, file, size ->
                assertEquals("blob", key)
                assertEquals(content.size.toLong(), size)
                file.appendBytes(
                    content.sliceArray(file.length().toInt() until minOf(file.length().toInt() + 4, content.size)),
                )
                file.length()
            }) {
                path = it
                assertFalse(it.contains("resume"))
                assertFalse(old.exists())
                assertTrue(content.contentEquals(File(it).readBytes()))
            }
            assertTrue(path.isNotEmpty())
            assertFalse(File(path).exists())
        }

    @Test fun wrongSignatureTruncatedResponseAndCancellationCleanUpPartialFiles() =
        runBlocking {
            for (mode in listOf("invalid", "stalled", "cancel")) {
                var opened = false
                val result =
                    runCatching {
                        stagePdf(record(), "candidate", cache.root, { _, file, size ->
                            when (mode) {
                                "invalid" -> file.writeBytes(ByteArray(size.toInt()))
                                "cancel" -> throw CancellationException("closed")
                            }
                            file.length()
                        }) { opened = true }
                    }
                assertTrue(result.isFailure)
                assertFalse(opened)
                assertTrue(File(cache.root, "candidate-pdf").listFiles().orEmpty().isEmpty())
            }
        }
}
