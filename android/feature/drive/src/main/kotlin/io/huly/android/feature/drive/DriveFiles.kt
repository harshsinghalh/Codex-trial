// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.CollectionLink
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.documentId
import io.huly.android.core.work.VERSION
import io.huly.android.feature.chunter.sharedMessage
import org.json.JSONArray
import org.json.JSONObject

internal const val DRIVE = "drive:class:Drive"
internal const val FOLDER = "drive:class:Folder"
internal const val FILE = "drive:class:File"
internal const val ROOT = "drive:ids:Root"
internal const val ISSUE = "tracker:class:Issue"
internal const val CHANNEL = "chunter:class:Channel"
internal const val ATTACHMENT = "attachment:class:Attachment"

internal data class StagedFile(
    val key: String,
    val name: String,
    val size: Long,
    val mime: String,
    val modified: Long,
) {
    fun metadata(): JSONObject =
        JSONObject()
            .put("file", key)
            .put("size", size)
            .put("type", mime)
            .put("lastModified", modified)
}

internal fun Record.isDrive() = type == DRIVE || type == FOLDER

internal fun Record.directory(title: String): JSONObject {
    require(isDrive() && title.isNotBlank())
    val parent = if (type == DRIVE) ROOT else id
    val path = JSONArray()
    if (type == FOLDER) {
        path.put(id)
        val previous = JSONObject(json).getJSONArray("path")
        for (i in 0 until previous.length()) path.put(previous.getString(i))
    }
    return JSONObject().put("title", title).put("parent", parent).put("path", path)
}

internal fun Record.driveId(): String = if (type == DRIVE) id else attr("space")

internal fun Record.newFolder(title: String) =
    Change(documentId(), FOLDER, driveId(), directory(title.trim()).toString(), create = true)

private fun Record.filePair(source: StagedFile): List<Change> {
    val versionId = documentId()
    val fileId = documentId()
    val file = directory(source.name).put("file", versionId).put("version", 1).put("versions", 0)
    val version = source.metadata().put("title", source.name).put("version", 1)
    return listOf(
        Change(fileId, FILE, driveId(), file.toString(), create = true),
        Change(versionId, VERSION, driveId(), version.toString(), true, CollectionLink(fileId, FILE, "versions")),
    )
}

internal fun Record.delivery(
    text: String,
    files: List<StagedFile>,
): List<Change> {
    if (isDrive()) {
        require(files.isNotEmpty())
        return files.flatMap { filePair(it) }
    }
    require(type == ISSUE || type == CHANNEL)
    val message = sharedMessage(text, files.size)
    val link = CollectionLink(message.id, message.type, "attachments")
    return listOf(message) +
        files.map {
            Change(documentId(), ATTACHMENT, message.space, it.metadata().put("name", it.name).toString(), true, link)
        }
}
