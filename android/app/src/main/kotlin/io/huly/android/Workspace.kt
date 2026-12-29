// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import android.content.Context
import androidx.compose.runtime.Stable
import io.huly.android.core.enginebridge.Accounts
import io.huly.android.core.enginebridge.LiveEditor
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.Resources
import io.huly.android.core.enginebridge.SyncConflict
import io.huly.android.core.enginebridge.collectChanges
import io.huly.android.core.enginebridge.connectionChanged
import io.huly.android.core.enginebridge.modelChanged
import io.huly.android.core.enginebridge.observe
import io.huly.android.core.enginebridge.refresh
import io.huly.android.core.enginebridge.syncConflict
import io.huly.android.core.enginebridge.synchronize
import io.huly.android.core.work.offline
import io.huly.android.core.work.pauseSync
import io.huly.android.core.work.requestDrain
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.Session
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class Page(
    val rows: PersistentList<Record> = persistentListOf(),
    val domain: String? = null,
    val status: String = "Opening encrypted workspace",
    val error: String? = null,
    val notice: String? = null,
    val conflict: SyncConflict? = null,
)

private const val STATUS_REFRESH = 1000L

@Stable
internal class Workspace(
    private val context: Context,
    val target: Target,
) {
    val editor = LiveEditor(target.profile)
    val resources = Resources(target.profile) { requestDrain(context, target.profile, target.space) }
    val page = MutableStateFlow(Page())
    val query = MutableStateFlow(Domain.Issues.page(target.profile.account))
    val visible = MutableStateFlow(true)
    private val paused = MutableStateFlow(offline(context, target.profile, target.space))

    val offlineMode = paused.asStateFlow()

    fun toggleOffline() {
        val next = !paused.value
        if (next) {
            io.huly.android.feature.love.OfficeCalls
                .leave()
        }
        pauseSync(context, target.profile, target.space, next)
        paused.value = next
    }

    private val invite = MutableStateFlow<String?>(null)
    private val directory by lazy { Accounts(context) }

    fun inviteUser(email: String) {
        page.update { it.copy(notice = "Sending invitation") }
        invite.value = email
    }

    suspend fun run() =
        withContext(Dispatchers.IO) {
            attempt {
                directory.local(target.profile, target.space).use { engine ->
                    if (engine.hasPending()) requestDrain(context, target.profile, target.space)
                    resources.local(engine) {
                        coroutineScope {
                            launch { observe(engine) }
                            launch { editor.local(engine) }
                            launch {
                                paused.collectLatest { stopped ->
                                    if (stopped) {
                                        page.update { it.copy(status = "Offline", error = null) }
                                    } else {
                                        attempt { synchronize(engine) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    private suspend fun observe(engine: Engine) {
        query.collectLatest { request ->
            page.update { it.copy(rows = persistentListOf(), domain = request.type) }
            engine.observe(request).catch { failed(it) }.collect { list ->
                page.update { it.copy(rows = list) }
            }
        }
    }

    private suspend fun synchronize(engine: Engine) {
        page.update { it.copy(status = "Connecting") }
        directory.connect(target.profile, target.space).use { channel ->
            resources.connected(channel) {
                coroutineScope {
                    launch { editor.online(channel, engine) }
                    launch { visible.collect(channel::backgroundInverted) }
                    launch { channel.collectChanges(context, engine) }
                    launch { monitor(channel, engine) }
                    launch { invitations(channel) }
                }
            }
        }
    }

    private suspend fun monitor(
        session: Session,
        engine: Engine,
    ) = coroutineScope {
        val generation = MutableStateFlow(0)
        launch {
            var previous = ""
            var blocked: String? = null
            while (isActive) {
                val status = session.state()
                if (status != previous) {
                    previous = status
                    resources.collaboration.connectionChanged(session, status)
                    page.update { it.copy(status = status) }
                    if (status == "Active") generation.update { it + 1 }
                }
                val current = engine.blockedTransaction()
                if (current != blocked || current == null && page.value.conflict != null) {
                    val review = current?.let(::syncConflict)
                    page.update { it.copy(conflict = review) }
                    blocked = current
                }
                delay(STATUS_REFRESH)
            }
        }
        generation.collectLatest { number ->
            if (number > 0) {
                attempt {
                    try {
                        session.synchronize(engine)
                    } catch (conflict: BridgeException.Conflict) {
                        if (engine.blockedTransaction() == null) throw conflict
                    }
                    resources.collaboration.modelChanged()
                }
                query.collectLatest { value -> attempt { session.refresh(engine, value) } }
            }
        }
    }

    private suspend fun invitations(session: Session) {
        invite.filterNotNull().collect { email ->
            attempt {
                session.invite(email)
                page.update { it.copy(notice = "Invitation sent") }
            }
            invite.value = null
        }
    }

    private suspend fun attempt(operation: suspend () -> Unit) {
        flow { emit(operation()) }.catch { failed(it) }.collect {}
    }

    private fun failed(cause: Throwable) {
        page.update { it.copy(error = context.failureText(cause), notice = null) }
    }
}

private fun Session.backgroundInverted(visible: Boolean) = background(!visible)
