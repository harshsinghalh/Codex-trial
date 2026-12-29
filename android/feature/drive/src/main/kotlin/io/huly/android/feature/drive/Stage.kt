// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.OpenableColumns
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.enginebridge.groupEnvelope
import io.huly.android.core.security.scope
import io.huly.android.core.work.fileMime
import io.huly.android.core.work.submitUpload
import io.huly.android.core.work.uploadDirectory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

private const val RESERVE = 64L * 1024 * 1024
private const val BUFFER = 64 * 1024
private const val MAX_NAME = 180

internal fun String.safeName(): String =
    substringAfterLast('/')
        .substringAfterLast('\\')
        .filter { !it.isISOControl() }
        .trim()
        .trim('.')
        .take(MAX_NAME)
        .ifEmpty { "Attachment" }

private fun Context.fileName(uri: Uri): String {
    val columns = arrayOf(OpenableColumns.DISPLAY_NAME)
    val label =
        contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    return label.orEmpty().safeName()
}

internal suspend fun Context.stage(
    directory: File,
    raw: String,
): StagedFile {
    val uri = Uri.parse(raw)
    val mode = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
    require(uri.scheme == "content")
    require(checkUriPermission(uri, Process.myPid(), Process.myUid(), mode) == PackageManager.PERMISSION_GRANTED)
    val name = fileName(uri)
    val mime = fileMime(contentResolver.getType(uri))
    val key = UUID.randomUUID().toString()
    val out = File(directory, key)
    requireNotNull(contentResolver.openInputStream(uri)).use { input ->
        input.copySafely(directory, out)
    }
    require(out.length() > 0)
    return StagedFile(key, name, out.length(), mime, out.lastModified())
}

private suspend fun InputStream.copySafely(
    directory: File,
    out: File,
) {
    out.outputStream().use { stream ->
        val buffer = ByteArray(BUFFER)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = read(buffer)
            if (count < 0) break
            if (directory.usableSpace < RESERVE) throw IOException("Insufficient space")
            stream.write(buffer, 0, count)
        }
        stream.fd.sync()
    }
}

private fun textFile(
    dir: File,
    text: String,
): StagedFile {
    val key = UUID.randomUUID().toString()
    val file = File(dir, key)
    file.outputStream().use { stream ->
        stream.write(text.toByteArray())
        stream.fd.sync()
    }
    return StagedFile(key, "Shared text.txt", file.length(), "text/plain", file.lastModified())
}

internal data class Destination(
    val profile: Profile,
    val space: Space,
    val record: Record,
)

internal suspend fun Context.queueShare(
    request: ShareRequest,
    target: Destination,
    client: Collaboration,
) = withContext(Dispatchers.IO) {
    val (profile, space, record) = target
    require(profile.account == client.account)
    require(request.streams.size <= MAX_STREAMS)
    val tenant = scope(profile.id, space.id)
    val job = UUID.randomUUID().toString()
    val directory = uploadDirectory(tenant, job)
    check(directory.mkdirs())
    var accepted = false
    try {
        val files = request.streams.map { stage(directory, it) }.toMutableList()
        if (record.isDrive() && request.text.isNotBlank()) files.add(textFile(directory, request.text))
        val edits = record.delivery(request.text, files)
        if (files.isEmpty()) {
            client.commit(edits)
        } else {
            val tx = groupEnvelope(edits, client.actor())
            val state = JSONObject().put("transaction", tx).put("files", JSONArray(files.map { it.metadata() }))
            withContext(NonCancellable) {
                client.data.save("transfer.$job", state.toString())
                try {
                    submitUpload(tenant, job, profile.id)
                    accepted = true
                } finally {
                    if (!accepted) client.data.save("transfer.$job", null)
                }
            }
        }
    } finally {
        if (!accepted) directory.deleteRecursively()
    }
}
