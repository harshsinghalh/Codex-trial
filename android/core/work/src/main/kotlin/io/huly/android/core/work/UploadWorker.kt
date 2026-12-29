// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.huly.android.core.enginebridge.Accounts
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.security.scope
import io.huly.android.core.work.offline
import io.huly.android.core.work.requestDrain
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

const val PROGRESS = "percent"
const val JOB = "transfer"
private const val TENANT = "workspace"
private const val UPLOADS = "file-transfers"
private const val HUNDRED = 100

fun Context.submitUpload(
    tenant: String,
    job: String,
    profile: String,
) {
    val request =
        OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(TENANT to tenant, JOB to job))
            .addTag(profile)
            .addTag("uploads.$tenant")
            .build()
    WorkManager
        .getInstance(this)
        .enqueueUniqueWork("upload.$job", ExistingWorkPolicy.KEEP, request)
        .result
        .get()
}

class UploadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    private val tenant = requireNotNull(inputData.getString(TENANT))
    private val job = requireNotNull(inputData.getString(JOB))

    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            try {
                transfer(Accounts(applicationContext))
            } catch (_: BridgeException.Network) {
                Result.retry()
            } catch (_: BridgeException.Resync) {
                Result.retry()
            } catch (_: BridgeException) {
                failed()
            } catch (_: SecurityException) {
                failed()
            } finally {
                applicationContext.getSystemService(NotificationManager::class.java)?.cancel(id.hashCode())
            }
        }

    private fun failed() = Result.failure(workDataOf(JOB to job))

    private suspend fun transfer(accounts: Accounts): Result {
        for (profile in accounts.list()) {
            val space = accounts.cached(profile).firstOrNull { scope(profile.id, it.id) == tenant } ?: continue
            return if (offline(applicationContext, profile, space)) Result.retry() else upload(accounts, profile, space)
        }
        return failed()
    }

    private suspend fun upload(
        accounts: Accounts,
        profile: Profile,
        space: Space,
    ): Result {
        val directory = applicationContext.uploadDirectory(tenant, job)
        val draft = "user.transfer.$job"
        accounts.local(profile, space).use { db ->
            val pending = db.draft(draft) ?: return Result.success()
            val plan = JSONObject(pending)
            val files = plan.getJSONArray("files")
            accounts.connect(profile, space).use { session ->
                send(db, session, directory, files) { offline(applicationContext, profile, space) }
            }
            db.apply(plan.getString("transaction"), true)
            requestDrain(applicationContext, profile, space)
            for (index in 0 until files.length()) {
                val key = files.getJSONObject(index).getString("file")
                db.saveDraft("system:upload:$key", null)
            }
            db.saveDraft(draft, null)
        }
        directory.deleteRecursively()
        return Result.success()
    }

    private suspend fun send(
        db: Engine,
        session: Session,
        folder: File,
        files: JSONArray,
        paused: () -> Boolean,
    ) {
        val total = (0 until files.length()).sumOf { files.getJSONObject(it).getLong("size") }
        var complete = 0L
        for (index in 0 until files.length()) {
            val file = files.getJSONObject(index)
            val key = file.getString("file")
            val size = file.getLong("size")
            val path = File(folder, key)
            if (path.length() != size) throw BridgeException.Storage()
            var sent = 0L
            while (sent < size) {
                currentCoroutineContext().ensureActive()
                if (paused()) throw BridgeException.Network()
                updateTransfer(((complete + sent) * HUNDRED / total).toInt(), true)
                sent = session.uploadNext(db, path.path, key, file.getString("type")).toLong()
            }
            complete += size
        }
    }
}

internal suspend fun CoroutineWorker.updateTransfer(
    percent: Int,
    upload: Boolean,
) {
    val notifications = requireNotNull(applicationContext.getSystemService(NotificationManager::class.java))
    setProgress(workDataOf(PROGRESS to percent))
    if (!notifications.areNotificationsEnabled()) return
    notifications.createNotificationChannel(
        NotificationChannel(UPLOADS, "File transfers", NotificationManager.IMPORTANCE_LOW),
    )
    val notice =
        Notification
            .Builder(applicationContext, UPLOADS)
            .setContentTitle(if (upload) "Uploading to Huly" else "Saving offline copy")
            .setSmallIcon(if (upload) android.R.drawable.stat_sys_upload else android.R.drawable.stat_sys_download)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(HUNDRED, percent, false)
            .build()
    notifications.notify(id.hashCode(), notice)
}

private val mimePattern = Regex("""[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+""")

fun fileMime(raw: String?): String =
    raw
        ?.substringBefore(';')
        ?.trim()
        ?.lowercase()
        ?.takeIf { it.matches(mimePattern) } ?: "application/octet-stream"

fun Context.uploadDirectory(
    scope: String,
    job: String,
): File = File(noBackupFilesDir, "uploads/$scope/$job")
