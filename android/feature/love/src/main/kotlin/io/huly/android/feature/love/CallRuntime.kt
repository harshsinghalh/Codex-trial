// SPDX-License-Identifier: EPL-2.0
@file:JvmName("CallRuntime")

package io.huly.android.feature.love

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.Space
import io.huly.android.nativebridge.OfficeAdmission
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val CHANNEL = "office-calls"
private const val ONGOING = 8312
private const val EXTRA = "session"
private const val HANG_UP = "io.huly.android.END_CALL"

object OfficeCalls {
    internal var current by mutableStateOf<Meeting?>(null)
        private set

    internal fun join(
        context: Context,
        client: Collaboration,
        profile: Profile,
        space: Space,
        room: Record,
        approval: OfficeAdmission? = null,
    ) {
        val video = room.videoMode() ?: approval?.let { room.videoMode(1) }
        if (video == null || current != null || profile.account != client.account) {
            approval?.close()
            return
        }
        val meeting = Meeting(client, profile, space, room, video) { approval }
        current = meeting
        runCatching {
            val start = Intent(context, CallService::class.java).putExtra(EXTRA, meeting.id)
            ContextCompat.startForegroundService(context, start)
        }.onFailure { finished(context, meeting, true) }
    }

    internal fun finished(
        context: Context,
        meeting: Meeting,
        failed: Boolean,
    ) {
        meeting.approvalHandle()?.close()
        if (current !== meeting) return
        current = null
        if (failed) {
            Toast
                .makeText(
                    context,
                    "Call ended. Check room access, device permissions and connection.",
                    Toast.LENGTH_LONG,
                ).show()
        }
    }

    fun leave() {
        current?.hangUp()
    }
}

internal fun Context.callNotification(
    key: String,
    video: Boolean,
): Notification {
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    val end =
        Intent(this, CallService::class.java)
            .setAction(HANG_UP)
            .setData(android.net.Uri.fromParts("huly-call", key, null))
            .putExtra(EXTRA, key)
    val stop = PendingIntent.getService(this, 0, end, flags)
    val caller =
        Person
            .Builder()
            .setName("Huly call")
            .setImportant(true)
            .build()
    val launch =
        packageManager
            .getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    return NotificationCompat
        .Builder(this, CHANNEL)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setSmallIcon(android.R.drawable.sym_call_outgoing)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .setContentIntent(launch?.let { PendingIntent.getActivity(this, 0, it, flags) })
        .setStyle(NotificationCompat.CallStyle.forOngoingCall(caller, stop).setIsVideo(video))
        .build()
}

internal fun requestedMeeting(intent: Intent?): Meeting? =
    OfficeCalls.current?.takeIf { it.id == intent?.getStringExtra(EXTRA) }

internal fun requestsHangUp(intent: Intent?): Boolean = intent?.action == HANG_UP

private fun CallService.foreground(
    meeting: Meeting,
    camera: Boolean,
) {
    var types = 0
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        types = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (camera) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
    }
    ServiceCompat.startForeground(this, ONGOING, callNotification(meeting.id, meeting.video), types)
}

internal fun CallService.begin(meeting: Meeting) {
    lifecycleScope.launch {
        var failed = false
        try {
            runCatching {
                val channel = NotificationChannel(CHANNEL, "Office calls", NotificationManager.IMPORTANCE_LOW)
                getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
                foreground(meeting, false)
                meeting.run(applicationContext) { camera -> foreground(meeting, camera) }
            }.onFailure {
                ensureActive()
                failed = true
            }
        } finally {
            OfficeCalls.finished(applicationContext, meeting, failed)
            finishMeeting(meeting)
        }
    }
}
