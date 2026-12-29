// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File

private val header = "%PDF-".toByteArray()
private const val FILE_ATTACHMENT = "attachment:class:Attachment"
private const val PERSON = "contact:class:Person"
private const val CANDIDATE = "recruit:mixin:Candidate"

fun Record.isCandidatePdf(person: String): Boolean {
    val row = JSONObject(json)
    return type == FILE_ATTACHMENT && person.isNotBlank() && row.optString("attachedTo") == person &&
        row.optString("attachedToClass") in setOf(PERSON, CANDIDATE) && row.optString("collection") == "attachments" &&
        row.optString("type").equals("application/pdf", ignoreCase = true) &&
        attr("file").isNotBlank() && row.optLong("size") >= header.size
}

private object Previews {
    private val active = mutableSetOf<File>()

    @Synchronized
    fun create(cache: File): File {
        val directory = File(cache, "candidate-pdf")
        check(directory.isDirectory || directory.mkdirs())
        directory.listFiles()?.filter { it.extension == "partial" && it !in active }?.forEach { it.delete() }
        return File.createTempFile("document-", ".partial", directory).also { active.add(it) }
    }

    @Synchronized
    fun release(file: File) {
        active.remove(file)
        check(file.delete() || !file.exists())
    }
}

internal suspend fun stagePdf(
    attachment: Record,
    person: String,
    cache: File,
    fetch: suspend (String, File, Long) -> Long,
    open: suspend (String) -> Unit,
) {
    require(attachment.isCandidatePdf(person))
    val size = JSONObject(attachment.json).getLong("size")
    val key = attachment.attr("file")
    require(key.isNotBlank() && size < cache.usableSpace)
    val file = Previews.create(cache)
    try {
        var received = 0L
        while (received < size) {
            currentCoroutineContext().ensureActive()
            val next = fetch(key, file, size)
            check(next > received && next <= size && file.length() == next)
            received = next
        }
        val actual = ByteArray(header.size)
        file.inputStream().buffered().use { check(it.read(actual) == actual.size && actual.contentEquals(header)) }
        currentCoroutineContext().ensureActive()
        open(file.path)
    } finally {
        Previews.release(file)
    }
}
