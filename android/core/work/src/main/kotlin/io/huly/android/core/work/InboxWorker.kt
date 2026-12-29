// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.huly.android.core.enginebridge.Accounts
import io.huly.android.core.security.Vault
import io.huly.android.core.security.scope
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

private const val DAY = 86400L
private const val MILLIS = 1000L
private const val MAX_ATTEMPTS = 3

class InboxWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    private val app = applicationContext
    private val checks = InboxChecks(app)
    private val prefs = checks.prefs
    private val frame = inputData.getString("frame")
    private val nonce = inputData.getString("reply")

    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val id = inputData.getString("recipient") ?: return@withContext Result.failure()
            inboxLock.withLock { execute(id) }
        }

    private fun execute(id: String): Result =
        try {
            val pending = nonce?.let { takeReply(id, it) }
            if (checks.enabled(id) && (nonce == null || pending != null)) {
                val accounts = Accounts(app)
                accounts.recipient(id)?.let { deliver(accounts, it, pending) }
            }
            Result.success()
        } catch (_: BridgeException.Network) {
            if (nonce == null && runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()
        } catch (_: BridgeException) {
            Result.failure()
        } catch (_: SecurityException) {
            Result.failure()
        } catch (_: JSONException) {
            Result.failure()
        } catch (_: IllegalArgumentException) {
            Result.failure()
        }

    private fun takeReply(
        id: String,
        token: String,
    ): JSONObject? {
        val item = app.replyQueue(id).take(token, System.currentTimeMillis())
        return item?.takeIf { app.replyAllowed() }
    }

    private fun deliver(
        accounts: Accounts,
        to: Recipient,
        pending: JSONObject?,
    ) {
        if (offline(app, to.profile, to.space)) return
        accounts.local(to.profile, to.space).use { engine ->
            val expected = frame?.let { JSONObject(engine.openNotification(it)).getString("id") }
            accounts.connect(to.profile, to.space).use { session ->
                if (pending == null) {
                    poll(to, engine, session, expected)
                } else if (app.replyAllowed()) {
                    session.replyToNotification(engine, pending.getString("id"), pending.getString("text"))
                    app.clearInboxAlert(to.id)
                }
            }
        }
    }

    private fun poll(
        to: Recipient,
        engine: Engine,
        session: Session,
        expected: String?,
    ) {
        val gateway = session.notificationsAvailable()
        if (gateway && checks.pushRequested(to.id)) renew(to.id, engine, session)
        val account = to.profile.account
        val raw = session.read("findAll", alertQuery(account, expected).parameters())
        val item = eligibleAlert(raw, account, expected) ?: return
        val sleeping = snoozed(engine.draft("user.inbox.snooze"), item.id, System.currentTimeMillis())
        val name = "recent.${to.id}"
        val recent = prefs.getString(name, null)?.split(',').orEmpty()
        if (!sleeping && scope(item.id) !in recent && app.notifyInbox(to, item, gateway)) {
            prefs.edit().putString(name, recentAlerts(recent, item.id).joinToString(",")).apply()
        }
    }

    private fun renew(
        id: String,
        engine: Engine,
        session: Session,
    ) {
        val expiry = "expires.$id"
        if (prefs.getLong(expiry, 0) > System.currentTimeMillis() / MILLIS + DAY) return
        val saved = Vault(app).read("relay.$id") ?: return
        val relay = JSONObject(saved)
        val device = JSONObject(engine.notificationRegistration()).getString("device")
        prefs.edit().putString("device.$id", device).apply()
        try {
            val receipt =
                session.registerNotifications(
                    engine,
                    relay.getString("provider"),
                    relay.getString("endpoint"),
                )
            prefs.edit().putLong(expiry, JSONObject(receipt).getLong("expiresAt")).apply()
        } catch (_: BridgeException) {
            // Retry registration on the next scheduled check. Inbox reads remain independent.
            prefs.edit().remove(expiry).apply()
        }
    }
}
