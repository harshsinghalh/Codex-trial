// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import io.huly.android.core.enginebridge.Accounts
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.security.Vault
import io.huly.android.core.security.scope
import io.huly.android.nativebridge.BridgeException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val INTERVAL = 30L
internal val inboxLock = Mutex()

fun alertScope(
    profile: Profile,
    space: Space,
): String = scope("inbox", profile.id, space.id)

internal data class Recipient(
    val profile: Profile,
    val space: Space,
) {
    val id = alertScope(profile, space)
}

internal fun Accounts.recipient(id: String): Recipient? =
    list().firstNotNullOfOrNull { profile ->
        cached(profile).firstOrNull { alertScope(profile, it) == id }?.let { Recipient(profile, it) }
    }

class InboxChecks(
    context: Context,
) {
    private val app = context.applicationContext
    internal val prefs = app.getSharedPreferences("inbox-delivery", Context.MODE_PRIVATE)
    private val jobs get() = WorkManager.getInstance(app)

    fun enabled(id: String): Boolean = prefs.getBoolean("on.$id", false)

    fun pushRequested(id: String): Boolean = enabled(id) && prefs.getBoolean("push.$id", false)

    fun allowPush(id: String) {
        if (enabled(id)) prefs.edit().putBoolean("push.$id", true).apply()
    }

    fun active(): List<String> =
        prefs.all.keys
            .filter { it.startsWith("on.") }
            .map { it.removePrefix("on.") }
            .filter(::pushRequested)

    fun enable(id: String) {
        prefs.edit().putBoolean("on.$id", true).apply()
        val constraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
        val job =
            PeriodicWorkRequestBuilder<InboxWorker>(INTERVAL, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setInputData(workDataOf("recipient" to id))
                .addTag(id)
                .build()
        jobs.enqueueUniquePeriodicWork("inbox.$id", ExistingPeriodicWorkPolicy.KEEP, job)
    }

    internal fun request(
        id: String,
        frame: String? = null,
        reply: String? = null,
    ) {
        val job =
            OneTimeWorkRequestBuilder<InboxWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(workDataOf("recipient" to id, "frame" to frame, "reply" to reply))
                .addTag(id)
                .build()
        jobs.enqueue(job)
    }

    fun receive(
        frame: String,
        instance: String? = null,
    ) {
        if (frame.toByteArray().size > PAYLOAD_LIMIT) return
        val device =
            try {
                JSONObject(frame).getString("device")
            } catch (_: JSONException) {
                return
            }
        active()
            .firstOrNull { (instance == null || instance == it) && prefs.getString("device.$it", null) == device }
            ?.let { request(it, frame) }
    }

    suspend fun updateEndpoint(
        id: String,
        provider: String,
        endpoint: String?,
    ) = inboxLock.withLock {
        if (pushRequested(id)) {
            val value = endpoint?.let { JSONObject().put("provider", provider).put("endpoint", it).toString() }
            Vault(app).update("relay.$id" to value)
            prefs.edit().remove("expires.$id").apply()
            request(id)
        }
    }

    suspend fun disable(
        profile: Profile,
        space: Space,
        remote: Boolean,
    ) = inboxLock.withLock {
        val id = alertScope(profile, space)
        val device = prefs.getString("device.$id", null)
        prefs
            .edit()
            .remove("on.$id")
            .remove("push.$id")
            .remove("device.$id")
            .remove("expires.$id")
            .remove("recent.$id")
            .apply()
        jobs.cancelAllWorkByTag(id)
        app.clearInboxAlert(id)
        app.replyQueue(id).clear()
        Vault(app).update("relay.$id" to null)
        if (device != null) revoke(Recipient(profile, space), device, remote)
    }

    private fun revoke(
        to: Recipient,
        device: String,
        remote: Boolean,
    ) {
        val accounts = Accounts(app)
        accounts.local(to.profile, to.space).use { engine ->
            try {
                if (!remote || offline(app, to.profile, to.space)) return@use
                accounts.connect(to.profile, to.space).use { it.unregisterNotifications(engine) }
            } catch (_: BridgeException) {
                // An unreachable gateway drops the registration at lease expiry.
            } finally {
                engine.forgetNotifications(device)
            }
        }
    }
}
