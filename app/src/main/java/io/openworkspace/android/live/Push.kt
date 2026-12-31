package io.openworkspace.android.live

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.work.*
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import io.openworkspace.android.*
import io.openworkspace.android.auth.Session
import io.openworkspace.android.data.*
import java.util.concurrent.TimeUnit

private const val CHANNEL = "workspace-activity"
private const val GROUP = "workspace-notices"

object Push {
    fun configured(context: Context) = FirebaseApp.getApps(context).any { it.name == FirebaseApp.DEFAULT_APP_NAME }
    fun enabled(app: WorkspaceApp, s: Session) = app.vault.read("push")?.text("key") == s.key

    @Synchronized fun set(app: WorkspaceApp, s: Session, org: String?, enable: Boolean) {
        val old = app.vault.read("push")?.takeIf { it.text("key") == s.key }
        if (!enable) {
            if (old == null)return
            DeviceRegistration.remove(s, old.string("id"))
            app.vault.write("push", null)
            app.getSystemService(NotificationManager::class.java).cancelAll()
            if (configured(app))FirebaseMessaging.getInstance().deleteToken()
            return
        }
        check(configured(app) && !org.isNullOrBlank())
        val manager = app.getSystemService(NotificationManager::class.java)
        check(manager.areNotificationsEnabled())
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Workspace activity", NotificationManager.IMPORTANCE_DEFAULT).apply {
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
        )
        val token = Tasks.await(FirebaseMessaging.getInstance().token, 20, TimeUnit.SECONDS)
        val id = DeviceRegistration.register(s, token, app.packageName)
        synchronized(app.vault) {
            check(s.active && app.vault.read("grant")?.text("key") == s.key)
            app.vault.write("push", json("id" to id, "key" to s.key, "org" to org, "last" to old?.text("last")))
        }
        if (old != null && old.text("id") != id) DeviceRegistration.remove(s, old.string("id"))
    }

    @Synchronized fun rotate(app: WorkspaceApp) {
        val saved = app.vault.read("push") ?: return
        val s = app.session() ?: return
        if (saved.text("key") != s.key)return
        if (s.allowed.isEmpty())s.discover()
        set(app, s, saved.string("org"), true)
    }

    @Synchronized fun deliver(app: WorkspaceApp, message: RemoteMessage) {
        if (app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && android.os.Build.VERSION.SDK_INT >= 33)return
        val age = System.currentTimeMillis() - message.sentTime
        if (age !in -60000L..(message.ttl.coerceIn(1, 86400) * 1000L))return
        synchronized(app.vault) {
            val saved = app.vault.read("push") ?: return
            if (saved.text("key") != app.vault.read("grant")?.text("key"))return
            val raw = message.data["ow"] ?: return
            val id = DeviceRegistration.notification(raw, saved.string("org")) ?: return
            if (saved.text("last") == id)return
            val intent = Intent(app, MainActivity::class.java).putExtra("ow", raw)
            val pending = PendingIntent.getActivity(app, id.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val alert = Notification.Builder(app, CHANNEL).setContentTitle("Open Workspace").setContentText("New workspace activity")
                .setContentIntent(pending).setSmallIcon(io.openworkspace.android.R.drawable.ic_notification).setGroup(GROUP).setOnlyAlertOnce(true)
                .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).setTimeoutAfter(86400000L).build()
            app.getSystemService(NotificationManager::class.java).notify(id.hashCode(), alert)
            app.vault.write("push", saved.put("last", id))
        }
    }
}
class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        val sync = OneTimeWorkRequestBuilder<RefreshPush>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(this).enqueueUniqueWork("push-refresh", ExistingWorkPolicy.REPLACE, sync)
    }
    override fun onMessageReceived(message: RemoteMessage) {
        if (message.notification != null)runCatching { Push.deliver(application as WorkspaceApp, message) }
    }
}
class RefreshPush(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = try {
        Push.rotate(applicationContext as WorkspaceApp)
        Result.success()
    } catch (_: Exception) {
        if (runAttemptCount < 4)Result.retry() else Result.failure()
    }
}
