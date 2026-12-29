// SPDX-License-Identifier: EPL-2.0
package io.huly.android;

import io.huly.android.core.work.InboxChecks;
import java.nio.charset.StandardCharsets;
import org.unifiedpush.android.connector.FailedReason;
import org.unifiedpush.android.connector.PushService;
import org.unifiedpush.android.connector.data.PushEndpoint;
import org.unifiedpush.android.connector.data.PushMessage;

/** Android service entry point. The workspace worker authenticates and opens the envelope. */
public final class DistributorInbox extends PushService {
    @Override
    public void onNewEndpoint(PushEndpoint endpoint, String instance) {
        AlertsKt.saveEndpoint(this, instance, endpoint.getUrl());
    }

    @Override
    public void onMessage(PushMessage message, String instance) {
        new InboxChecks(this).receive(new String(message.getContent(), StandardCharsets.UTF_8), instance);
    }

    @Override
    public void onRegistrationFailed(FailedReason reason, String instance) {
        AlertsKt.saveEndpoint(this, instance, null);
    }

    @Override
    public void onUnregistered(String instance) {
        AlertsKt.saveEndpoint(this, instance, null);
    }
}
