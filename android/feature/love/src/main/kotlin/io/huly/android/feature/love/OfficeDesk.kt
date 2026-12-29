// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.enginebridge.meetingRoom
import io.huly.android.core.enginebridge.withOfficeLobby
import io.huly.android.nativebridge.OfficeAction
import io.huly.android.nativebridge.OfficeBoard
import io.huly.android.nativebridge.OfficePrompt
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

private const val RECONNECT_MS = 5000L
private const val JOIN_WINDOW_MS = 15000L

@Immutable
internal data class Request(
    val id: String,
    val name: String,
    val room: String,
    val invitation: Boolean,
)

private fun OfficePrompt.request() = Request(id, person, room, invitation)

@Stable
internal class Admission(
    val title: String,
    val enter: () -> Unit,
    val discard: () -> Unit,
)

@Stable
class OfficeDesk internal constructor(
    internal val client: Collaboration,
    internal val send: (OfficeAction) -> Unit,
) {
    internal var self by mutableStateOf<String?>(null)
        private set
    internal var incoming by mutableStateOf<Request?>(null)
        private set
    internal var waiting by mutableStateOf<Request?>(null)
        private set
    internal var ready by mutableStateOf<Admission?>(null)
        private set

    internal fun receive(
        board: OfficeBoard,
        offer: Admission?,
    ) {
        self = board.employee
        incoming = board.incoming?.request()
        waiting = board.outgoing?.request()
        if (offer != null) {
            ready?.discard?.invoke()
            ready = offer
        }
    }

    internal fun complete(
        offer: Admission,
        enter: Boolean,
    ) {
        if (ready !== offer) return
        ready = null
        if (enter) offer.enter() else offer.discard()
    }

    internal fun reset() {
        self = null
        incoming = null
        waiting = null
        ready?.discard?.invoke()
        ready = null
    }
}

@Composable
fun rememberOfficeDesk(
    profile: Profile,
    space: Space,
    client: Collaboration,
    connected: Boolean,
): OfficeDesk {
    val context = LocalContext.current
    var visible by remember { mutableStateOf(false) }
    LifecycleStartEffect(client) {
        visible = true
        onStopOrDispose { visible = false }
    }
    val call = OfficeCalls.current
    val inSession = call?.status == "Connected" && call.media != null
    val active = connected && visible && (call == null || inSession)
    val occupied = call?.source?.id
    val actions = remember(profile, space, client, active, occupied) { Channel<OfficeAction>(1) }
    val desk = remember(actions) { OfficeDesk(client) { actions.trySend(it) } }
    LaunchedEffect(desk) {
        if (active) {
            desk.listen(space.id, occupied, actions) { board ->
                board.notice?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                val offer =
                    board.admission?.let { handle ->
                        val room = handle.meetingRoom()
                        Admission(room.title, {
                            OfficeCalls.join(context, client, profile, space, room, handle)
                        }, handle::close)
                    }
                desk.receive(board, offer)
            }
        }
    }
    val permission = desk.ready
    LaunchedEffect(desk, permission) {
        if (permission != null) {
            delay(JOIN_WINDOW_MS)
            desk.complete(permission, false)
        }
    }
    return desk
}

private suspend fun OfficeDesk.listen(
    workspace: String,
    occupied: String?,
    actions: Channel<OfficeAction>,
    update: (OfficeBoard) -> Unit,
) {
    while (true) {
        val result =
            runCatching {
                client.withOfficeLobby(workspace, occupied, { actions.tryReceive().getOrNull() }, update)
            }
        reset()
        currentCoroutineContext().ensureActive()
        if (result.isSuccess) break
        actions.tryReceive()
        delay(RECONNECT_MS)
    }
}
