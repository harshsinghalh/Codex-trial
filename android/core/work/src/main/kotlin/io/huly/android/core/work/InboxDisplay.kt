// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val CHANNEL = "huly-inbox"
private const val ANSWER = "answer"
private const val INBOX_ID = 11
private const val PATH_LENGTH = 2

private fun Context.privateInbox(): Boolean =
    getSharedPreferences("appearance", Context.MODE_PRIVATE).getBoolean("lock", false)

internal fun Context.replyAllowed(): Boolean =
    !privateInbox() && getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false

internal fun Context.clearInboxAlert(id: String) {
    getSystemService(NotificationManager::class.java)?.cancel(id, INBOX_ID)
}

fun Context.hideInboxAlerts() {
    val manager = getSystemService(NotificationManager::class.java) ?: return
    manager.activeNotifications
        .filter { it.id == INBOX_ID && it.notification.channelId == CHANNEL }
        .forEach { manager.cancel(it.tag, it.id) }
}

internal fun Context.notifyInbox(
    to: Recipient,
    item: InboxAlert,
    gateway: Boolean,
): Boolean {
    val manager = requireNotNull(getSystemService(NotificationManager::class.java))
    val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "Inbox", NotificationManager.IMPORTANCE_DEFAULT))
    val allowed =
        manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE
    if (allowed) {
        val visible = !privateInbox()
        val notification = inboxMessage(to, item, gateway, intent)
        manager.notify(to.id, INBOX_ID, notification)
        // The user might have enabled app lock between construction and posting.
        if (visible && privateInbox()) clearInboxAlert(to.id)
    }
    return allowed
}

internal fun Context.inboxMessage(
    to: Recipient,
    item: InboxAlert,
    gateway: Boolean,
    launch: Intent,
): Notification {
    val hidden = privateInbox()
    val root = to.profile.front.trimEnd('/')
    launch.action = Intent.ACTION_VIEW
    launch.data = Uri.parse("$root/workbench/${to.space.id}/inbox/${item.id}")
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    val content = PendingIntent.getActivity(this, to.id.hashCode(), launch, flags)
    val message =
        Notification
            .Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_inbox)
            .setContentTitle(if (hidden) "Huly" else item.title)
            .setContentText(if (hidden) "New inbox notification" else item.body)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setContentIntent(content)
            .setAutoCancel(true)
    if (gateway && item.canReply && !hidden) message.addAction(inlineAction(to.id, item.id))
    return message.build()
}

private fun Context.inlineAction(
    id: String,
    notice: String,
): Notification.Action {
    val target =
        Intent(this, InboxReplyReceiver::class.java).apply {
            data = Uri.parse("huly-inbox://reply/$id/$notice")
        }
    val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    val send = PendingIntent.getBroadcast(this, 0, target, mutable or PendingIntent.FLAG_UPDATE_CURRENT)
    val action = Notification.Action.Builder(null, "Reply", send)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) action.setAuthenticationRequired(true)
    return action.addRemoteInput(RemoteInput.Builder(ANSWER).setLabel("Reply").build()).build()
}

class InboxReplyReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val app = context.applicationContext
        val path = intent.data?.pathSegments.orEmpty()
        val text =
            RemoteInput
                .getResultsFromIntent(intent)
                ?.getCharSequence(ANSWER)
                ?.toString()
                .orEmpty()
        val valid = path.size == PATH_LENGTH && validNotice(path.last()) && app.replyAllowed()
        if (!valid || text.isBlank() || text.toByteArray().size > PAYLOAD_LIMIT) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                queue(app, path.first(), path.last(), text)
            } finally {
                pending.finish()
            }
        }
    }

    private fun queue(
        app: Context,
        id: String,
        notice: String,
        text: String,
    ) {
        val checks = InboxChecks(app)
        val nonce =
            app.replyQueue(id).enqueue(notice, text, System.currentTimeMillis()) {
                checks.enabled(id) && app.replyAllowed()
            }
        if (nonce != null) checks.request(id, reply = nonce)
    }
}
