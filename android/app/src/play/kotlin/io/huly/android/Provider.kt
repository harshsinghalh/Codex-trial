// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import android.app.Activity
import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import io.huly.android.core.work.InboxChecks

internal const val PROVIDER = "fcm"

internal fun subscribe(
    activity: Activity,
    id: String,
    report: (String) -> Unit,
) {
    if (FirebaseApp.getApps(activity).isEmpty()) {
        report("Firebase is unconfigured. Periodic checks are on.")
    } else {
        FirebaseMessaging.getInstance().token.addOnCompleteListener(activity) { task ->
            if (task.isSuccessful) {
                activity.saveEndpoint(id, task.result)
                report("Firebase registration requested. Periodic checks are on.")
            } else {
                report("Firebase is unavailable. Periodic checks are on.")
            }
        }
    }
}

internal fun Context.unsubscribe(id: String) {
    val other = InboxChecks(this).active().any { it != id }
    if (!other && FirebaseApp.getApps(this).isNotEmpty()) FirebaseMessaging.getInstance().deleteToken()
}
