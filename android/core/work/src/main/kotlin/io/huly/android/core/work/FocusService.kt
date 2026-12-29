// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CHANNEL = "focus-clock"
private const val NOTIFICATION = 5964
private const val PAUSE = "io.huly.android.focus.PAUSE"
private const val CHECKPOINT = 15000L

suspend fun Context.startFocus(
    target: TimeTarget,
    previous: FocusSession?,
    note: String? = null,
) = withContext(Dispatchers.IO) {
    val timers = focusBook()
    val started = timers.start(target, previous, SystemClock.elapsedRealtime(), System.currentTimeMillis(), note)
    runCatching {
        val intent = Intent(this@startFocus, FocusService::class.java)
        ContextCompat.startForegroundService(this@startFocus, intent)
    }.onFailure { timers.interrupt(started) }.getOrThrow()
    Unit
}

internal fun Context.focusNotification(
    run: Running,
    now: Long,
    timestamp: Long,
): Notification {
    val manager = requireNotNull(getSystemService(NotificationManager::class.java))
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "Focus timer", NotificationManager.IMPORTANCE_LOW))
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    val pause =
        Intent(this, FocusService::class.java)
            .setAction(PAUSE)
            .setData(Uri.fromParts("huly-focus", run.token, null))
    val action = PendingIntent.getService(this, 0, pause, flags)
    val category =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Notification.CATEGORY_STOPWATCH
        } else {
            Notification.CATEGORY_SERVICE
        }
    val builder =
        Notification
            .Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_focus)
            .setContentTitle("Focus timer running")
            .setContentText("Open Huly to review or log time")
            .setCategory(category)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setWhen(timestamp - run.session.duration(now))
            .setUsesChronometer(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Pause", action).build())
    packageManager.getLaunchIntentForPackage(packageName)?.let {
        builder.setContentIntent(PendingIntent.getActivity(this, 0, it, flags))
    }
    return builder.build()
}

class FocusService : Service() {
    private val jobs = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observer: Job? = null
    private var current: Pair<FocusBook, Running>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ) = dispatch(focusBook(), intent, startId)

    internal fun dispatch(
        timers: FocusBook,
        intent: Intent?,
        startId: Int,
    ): Int {
        val run = timers.active.value
        if (run == null) {
            stopSelfResult(startId)
        } else if (intent?.action == PAUSE) {
            if (intent.data?.schemeSpecificPart == run.token) {
                jobs.launch(Dispatchers.IO) { stopClock(timers, run) }
            }
        } else {
            promote(timers, run, startId)
        }
        return START_NOT_STICKY
    }

    private fun promote(
        timers: FocusBook,
        run: Running,
        startId: Int,
    ) {
        val result =
            runCatching {
                val notification = focusNotification(run, SystemClock.elapsedRealtime(), System.currentTimeMillis())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } else {
                    startForeground(NOTIFICATION, notification)
                }
            }
        if (result.isFailure) {
            timers.interrupt(run)
            stopSelfResult(startId)
            return
        }
        current = timers to run
        observer?.cancel()
        observer =
            jobs.launch {
                val checkpoint = launch(Dispatchers.IO) { persistUntilPaused(timers, run) }
                timers.active.first { it !== run }
                checkpoint.cancel()
                if (timers.active.value == null && current?.second === run) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
    }

    private suspend fun persistUntilPaused(
        timers: FocusBook,
        run: Running,
    ) {
        flow {
            while (timers.active.value === run) {
                delay(CHECKPOINT)
                emit(timers.checkpoint(run, SystemClock.elapsedRealtime()))
            }
        }.catch { timers.interrupt(run) }.collect {}
    }

    private fun stopClock(
        timers: FocusBook,
        run: Running,
    ) {
        runCatching { timers.pause(run, SystemClock.elapsedRealtime()) }.onFailure { timers.interrupt(run) }
    }

    override fun onDestroy() {
        jobs.cancel()
        current?.let { (timers, run) ->
            if (timers.active.value === run) {
                CoroutineScope(Dispatchers.IO).launch { stopClock(timers, run) }
            }
        }
        super.onDestroy()
    }
}
