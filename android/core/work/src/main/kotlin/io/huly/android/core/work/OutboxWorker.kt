// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.huly.android.core.enginebridge.Accounts
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.enginebridge.flush
import io.huly.android.core.security.scope
import io.huly.android.nativebridge.BridgeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val JOB_SCOPE = "workspace"

private const val OFFLINE = "disconnected-workspaces"

private fun Context.paused(id: String): Boolean =
    getSharedPreferences(OFFLINE, Context.MODE_PRIVATE).getBoolean(id, false)

fun offline(
    context: Context,
    profile: Profile,
    space: Space,
): Boolean = context.paused(scope(profile.id, space.id))

fun pauseSync(
    context: Context,
    profile: Profile,
    space: Space,
    pause: Boolean,
) {
    val id = scope(profile.id, space.id)
    context
        .getSharedPreferences(OFFLINE, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(id, pause)
        .apply()
    if (pause)WorkManager.getInstance(context).cancelUniqueWork(id)
}

fun requestDrain(
    context: Context,
    profile: Profile,
    space: Space,
) {
    val id = scope(profile.id, space.id)
    if (context.paused(id))return
    val work =
        OneTimeWorkRequestBuilder<OutboxWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(workDataOf(JOB_SCOPE to id))
            .addTag(profile.id)
            .build()
    WorkManager.getInstance(context).enqueueUniqueWork(id, ExistingWorkPolicy.APPEND_OR_REPLACE, work)
}

class OutboxWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val target = inputData.getString(JOB_SCOPE) ?: return@withContext Result.failure()
            try {
                flushPending(target)
                Result.success()
            } catch (_: BridgeException.Network) {
                Result.retry()
            } catch (_: BridgeException.Resync) {
                Result.retry()
            } catch (_: BridgeException) {
                Result.failure()
            } catch (_: SecurityException) {
                Result.failure()
            }
        }

    private fun flushPending(target: String) {
        if (applicationContext.paused(target))return
        val accounts = Accounts(applicationContext)
        for (profile in accounts.list()) {
            val space = accounts.cached(profile).firstOrNull { scope(profile.id, it.id) == target } ?: continue
            accounts.local(profile, space).use { engine ->
                if (!engine.hasPending()) return
                accounts.connect(profile, space).use { it.flush(engine) }
            }
        }
    }
}
