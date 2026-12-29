// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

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
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.security.scope
import io.huly.android.core.work.offline
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.cacheDownload
import io.huly.android.nativebridge.releaseDownload
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

const val VERSION = "drive:class:FileVersion"
const val PIN_INDEX = "drive.pins"
private const val INDEX = "user.$PIN_INDEX"
private const val SCOPE_KEY = "workspace"
const val QUOTA_KEY = "drive.quota"
const val DEFAULT_MB = 256
private const val MEBIBYTE = 1024L * 1024
private const val MAX_MB = 4096
private const val HASH_LENGTH = 64

fun quotaMb(raw: String?): Int = raw?.toIntOrNull()?.takeIf { it in 0..MAX_MB } ?: DEFAULT_MB

private fun quota(raw: String?) = (quotaMb(raw) * MEBIBYTE).toULong()

suspend fun Context.resizeCache(
    tenant: String,
    client: Collaboration,
    mb: Int,
) = withContext(Dispatchers.IO) {
    require(mb in 0..MAX_MB)
    pins.withLock {
        io.huly.android.nativebridge
            .trimDownloads(pinDirectory(tenant).path, quota(mb.toString()))
        client.data.save(QUOTA_KEY, mb.toString())
    }
}

private const val FULL = 100
private val pins = Mutex()

data class LocalVersion(
    val id: String,
    val title: String,
    val number: Int,
    val type: String,
    val hash: String,
)

fun savedVersions(raw: String?): PersistentList<LocalVersion> {
    val entries = JSONObject(raw ?: "{}")
    return entries
        .keys()
        .asSequence()
        .map { id ->
            val entry = entries.getJSONObject(id)
            val hash = entry.getString("hash")
            require(hash.length == HASH_LENGTH && hash.all { it in 'a'..'f' || it in '0'..'9' })
            LocalVersion(id, entry.getString("title"), entry.getInt("version"), fileMime(entry.optString("type")), hash)
        }.sortedBy { it.title }
        .toList()
        .toPersistentList()
}

fun Context.pinDirectory(tenant: String): File = File(noBackupFilesDir, "offline/$tenant")

fun pinName(
    tenant: String,
    id: String,
) = "pin." + scope(tenant, id)

suspend fun Context.keep(
    profile: Profile,
    space: Space,
    client: Collaboration,
    version: Record,
) = withContext(Dispatchers.IO) {
    require(profile.account == client.account && version.type == VERSION)
    val tenant = scope(profile.id, space.id)
    val name = pinName(tenant, version.id)
    val work =
        OneTimeWorkRequestBuilder<PinWorker>()
            .setInputData(workDataOf(SCOPE_KEY to tenant, JOB to name))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag(profile.id)
            .addTag("pins.$tenant")
            .addTag(name)
            .build()
    client.data.save(name, version.json)
    WorkManager
        .getInstance(this@keep)
        .enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, work)
        .result
        .get()
    Unit
}

suspend fun Context.forget(
    tenant: String,
    client: Collaboration,
    version: LocalVersion,
) = withContext(Dispatchers.IO) {
    pins.withLock {
        val index = JSONObject(client.data.draft(PIN_INDEX) ?: "{}")
        val old = index.getJSONObject(version.id)
        require(old.getString("hash") == version.hash)
        index.remove(version.id)
        if (savedVersions(index.toString()).none { it.hash == version.hash }) {
            releaseDownload(pinDirectory(tenant).path, version.hash, quota(client.data.draft(QUOTA_KEY)))
        }
        client.data.save(PIN_INDEX, index.toString())
    }
}

class PinWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    private val tenant = requireNotNull(inputData.getString(SCOPE_KEY))
    private val name = requireNotNull(inputData.getString(JOB))
    private val directory get() = applicationContext.pinDirectory(tenant)

    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            try {
                download(Accounts(applicationContext))
            } catch (_: BridgeException.Network) {
                Result.retry()
            } catch (_: BridgeException.Resync) {
                Result.retry()
            } catch (_: BridgeException) {
                Result.failure()
            } catch (_: java.io.IOException) {
                Result.failure()
            } catch (_: org.json.JSONException) {
                Result.failure()
            } catch (_: SecurityException) {
                Result.failure()
            } finally {
                applicationContext.getSystemService(NotificationManager::class.java)?.cancel(id.hashCode())
            }
        }

    private suspend fun download(accounts: Accounts): Result {
        for (profile in accounts.list()) {
            val space = accounts.cached(profile).firstOrNull { scope(profile.id, it.id) == tenant } ?: continue
            return if (offline(applicationContext, profile, space)) Result.retry() else runPin(accounts, profile, space)
        }
        return Result.failure()
    }

    private suspend fun runPin(
        accounts: Accounts,
        profile: Profile,
        space: Space,
    ): Result {
        accounts.local(profile, space).use { db ->
            val raw = db.draft("user.$name") ?: return Result.success()
            val record = JSONObject(raw)
            require(name == pinName(tenant, record.getString("_id")))
            val partial = File(directory, "$name.partial")
            directory.mkdirs()
            accounts.connect(profile, space).use { session ->
                fetch(session, db, record, partial) { offline(applicationContext, profile, space) }
            }
            finish(db, record, partial)
        }
        return Result.success()
    }

    private suspend fun fetch(
        session: io.huly.android.nativebridge.Session,
        db: Engine,
        record: JSONObject,
        partial: File,
        paused: () -> Boolean,
    ) {
        val size = record.getLong("size")
        val key = record.getString("file")
        if (size < 0 || partial.length() > size) throw BridgeException.Storage()
        if (size == 0L && !partial.exists()) partial.createNewFile()
        var received = partial.length()
        while (received < size) {
            currentCoroutineContext().ensureActive()
            if (paused()) throw BridgeException.Network()
            updateTransfer((received.toDouble() * FULL / size).toInt(), false)
            received = session.downloadNext(db, key, partial.path, size.toULong()).toLong()
        }
    }

    private suspend fun finish(
        db: Engine,
        record: JSONObject,
        partial: File,
    ) {
        pins.withLock {
            val hash = cacheDownload(directory.path, partial.path, quota(db.draft("user.$QUOTA_KEY")))
            val index = JSONObject(db.draft(INDEX) ?: "{}")
            index.put(record.getString("_id"), record.put("hash", hash))
            db.saveDraft(INDEX, index.toString())
            db.saveDraft("user.$name", null)
        }
    }
}
