// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love;

import android.content.Intent;
import androidx.lifecycle.LifecycleService;

/** Owns one foreground call and rejects intents left over from earlier calls. */
public final class CallService extends LifecycleService {
    private Meeting running;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        Meeting requested = CallRuntime.requestedMeeting(intent);
        if (requested == null) {
            if (running == null) stopSelf(startId);
        } else if (CallRuntime.requestsHangUp(intent)) {
            requested.hangUp();
        } else if (running == null) {
            running = requested;
            CallRuntime.begin(this, requested);
        }
        return START_NOT_STICKY;
    }

    void finishMeeting(Meeting meeting) {
        if (running != meeting) return;
        running = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        if (running != null) running.hangUp();
        super.onTaskRemoved(rootIntent);
    }
}
