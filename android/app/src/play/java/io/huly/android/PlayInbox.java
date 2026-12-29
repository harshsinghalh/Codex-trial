// SPDX-License-Identifier: EPL-2.0
package io.huly.android;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import io.huly.android.core.work.InboxChecks;
import org.json.JSONObject;

/** Receives only data envelopes. A refreshed token belongs to opted-in workspaces. */
public final class PlayInbox extends FirebaseMessagingService {
    @Override
    public void onNewToken(String token) {
        for (String id : new InboxChecks(this).active()) {
            AlertsKt.saveEndpoint(this, id, token);
        }
    }

    @Override
    public void onMessageReceived(RemoteMessage message) {
        new InboxChecks(this).receive(new JSONObject(message.getData()).toString(), null);
    }
}
