// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import android.app.Activity
import android.content.Context
import org.unifiedpush.android.connector.UnifiedPush

internal const val PROVIDER = "unifiedpush"

internal fun subscribe(
    activity: Activity,
    id: String,
    report: (String) -> Unit,
) {
    UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { found ->
        if (found) {
            UnifiedPush.register(activity, id)
            report("UnifiedPush registration requested. Periodic checks are on.")
        } else {
            report("No default UnifiedPush distributor. Periodic checks are on.")
        }
    }
}

internal fun Context.unsubscribe(id: String) = UnifiedPush.unregister(this, id)
