// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import io.huly.android.nativebridge.OfficeAdmission
import io.huly.android.nativebridge.OfficeCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Keep acquisition and cleanup together even when the caller hangs up during a blocking RPC. */
suspend fun Collaboration.withOfficeCall(
    workspace: String,
    room: String,
    video: Boolean,
    admission: OfficeAdmission? = null,
    block: suspend (OfficeCall) -> Unit,
) {
    withContext(Dispatchers.IO) {
        val active = checkNotNull(session.value)
        check(active.workspaceId() == workspace)
        active.officeCall(account, room, video, admission).use { call ->
            try {
                ensureActive()
                check(session.value === active)
                withContext(Dispatchers.Main.immediate) { block(call) }
            } finally {
                call.leave()
            }
        }
    }
}
