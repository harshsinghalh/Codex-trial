// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import io.huly.android.nativebridge.OfficeAction
import io.huly.android.nativebridge.OfficeAdmission
import io.huly.android.nativebridge.OfficeBoard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

fun OfficeAdmission.meetingRoom(): Record = JSONObject(roomJson()).record()

/** Stop on logout, socket replacement or UI disposal. Never persist requests or replies. */
suspend fun Collaboration.withOfficeLobby(
    workspace: String,
    occupied: String?,
    next: () -> OfficeAction?,
    update: (OfficeBoard) -> Unit,
) {
    withContext(Dispatchers.IO) {
        val active = checkNotNull(session.value)
        check(active.workspaceId() == workspace)
        active.officeLobby(account, occupied)?.use { lobby ->
            try {
                while (true) {
                    ensureActive()
                    check(session.value === active)
                    val board = lobby.step(next())
                    var delivered = false
                    try {
                        withContext(Dispatchers.Main.immediate) {
                            check(session.value === active)
                            update(board)
                            delivered = true
                        }
                    } finally {
                        if (!delivered) board.admission?.close()
                    }
                }
            } finally {
                lobby.leave()
            }
        }
    }
}
