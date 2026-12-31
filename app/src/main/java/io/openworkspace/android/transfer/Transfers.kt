package io.openworkspace.android.transfer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import androidx.work.*
import io.openworkspace.android.WorkspaceApp
import io.openworkspace.android.auth.*
import io.openworkspace.android.data.*
import java.io.*
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

class Transfers(private val app: WorkspaceApp) {
    private val vault get() = app.vault
    private val resolver get() = app.contentResolver
    private val manager get() = WorkManager.getInstance(app)
    val label = MutableStateFlow("")
    val ready = MutableStateFlow(false)
    val finished = MutableStateFlow(0L)

    @Synchronized fun restore(s: Session) {
        val rec = vault.read("transfer") ?: return
        if (rec.text("key") != s.key) {
            clear(rec)
            return
        }
        ready.value = true
        if (label.value.isEmpty())label.value = "An upload is pending"
    }

    @Synchronized fun start(s: Session, uri: Uri, folder: String?) {
        require(uri.scheme == "content" && s.active && vault.read("transfer") == null)
        resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            vault.write("transfer", json("uri" to uri.toString(), "key" to s.key, "folder" to folder, "nonce" to UUID.randomUUID().toString()))
        } catch (e: Exception) {
            release(uri)
            throw e
        }
        ready.value = true
        resume(s)
    }

    @Synchronized fun resume(s: Session) {
        val rec = vault.read("transfer") ?: return
        check(s.active && rec.text("key") == s.key)
        val run = UUID.randomUUID().toString()
        vault.write("transfer", rec.put("run", run))
        label.value = "Waiting for a connection"
        val work = OneTimeWorkRequestBuilder<UploadWorker>().setInputData(workDataOf("run" to run))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        manager.enqueueUniqueWork("workspace.upload", ExistingWorkPolicy.REPLACE, work)
    }
    private fun release(uri: Uri) {
        runCatching { resolver.releasePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }
    private fun clear(rec: JSONObject) {
        vault.write("transfer", null)
        release(rec.string("uri").toUri())
        ready.value = false
        label.value = ""
    }
    fun cancel(s: Session) {
        val id = synchronized(this) {
            val rec = vault.read("transfer") ?: return
            check(rec.text("key") == s.key)
            manager.cancelUniqueWork("workspace.upload")
            clear(rec)
            rec.text("upload")
        }
        if (id != null) s.call(Op.CancelUpload, json("upload" to id))
    }
    fun upload(s: Session, run: String, stopped: () -> Boolean) {
        val rec = vault.read("transfer") ?: return
        fun verify() {
            check(!stopped() && s.active && rec.text("key") == s.key && rec.text("run") == run && vault.read("transfer")?.text("run") == run)
        }
        verify()
        if (s.allowed.isEmpty())s.discover()
        val uri = rec.string("uri").toUri()
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst())it.getString(0)else null
        } ?: "Upload"
        fun open() = resolver.openInputStream(uri) ?: throw FileNotFoundException()
        label.value = "Checking the file…"
        val (size, hash) = Tus.digest(open()) { check(!stopped() && s.active) }
        check(!rec.has("hash") || hash == rec.string("hash"))
        synchronized(this) {
            verify()
            vault.write("transfer", rec.put("hash", hash))
        }
        val previous = rec.text("upload")
        val info = (
            if (previous == null) {
                s.call(
                    Op.Upload,
                    json(
                        "name" to name,
                        "folder" to rec.text("folder"),
                        "mediaType" to resolver.getType(uri),
                        "size" to size,
                        "sha256" to hash
                    ),
                    key = rec.string("nonce")
                )
            } else {
                s.call(Op.UploadStatus, json("upload" to previous), true)
            }
            ) as JSONObject
        synchronized(this) {
            verify()
            vault.write("transfer", rec.put("upload", info.string("id")))
        }
        Tus.send(s, info, size, ::open) { offset ->
            verify()
            label.value = "Uploading · ${(100.0 * offset / size.coerceAtLeast(1)).toInt()}%"
        }
        synchronized(this) {
            verify()
            clear(rec)
            finished.value++
        }
    }

    @Synchronized fun failed(run: String) {
        if (vault.read("transfer")?.text("run") == run)label.value = "Upload interrupted. Resume with the same file."
    }
    fun download(s: Session, item: Item, uri: Uri) {
        require(uri.scheme == "content" && item.type == "upload" && !ready.value)
        try {
            val sink = resolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException()
            sink.use { Tus.download(s, item.id, it) }
        } catch (e: Exception) {
            runCatching { android.provider.DocumentsContract.deleteDocument(resolver, uri) }
            throw e
        }
    }
}

class UploadWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext as WorkspaceApp
        val run = inputData.getString("run") ?: return Result.failure()
        return try {
            val s = app.session() ?: return Result.failure()
            app.transfers.upload(s, run) { isStopped }
            Result.success()
        } catch (e: Exception) {
            runCatching { app.transfers.failed(run) }
            if (e is IOException && e !is SessionLost && e !is DecisionNeeded && e !is InvalidReply &&
                (e !is Failure || e.status >= 500 || e.status in setOf(409, 429)) && runAttemptCount < 4
            ) {
                Result.retry()
            } else {
                Result.failure()
            }
        }
    }
}
