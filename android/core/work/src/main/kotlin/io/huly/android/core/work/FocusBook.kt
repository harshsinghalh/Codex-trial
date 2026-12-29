// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import android.content.Context
import android.os.SystemClock
import io.huly.android.core.enginebridge.documentId
import io.huly.android.core.security.Vault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class Running(
    val session: FocusSession,
    val token: String = documentId(),
)

internal class FocusBook(
    private val load: (String) -> String?,
    private val persist: (String, String?) -> Unit,
) {
    private val live = MutableStateFlow<Running?>(null)
    val active = live.asStateFlow()
    private val revision = MutableStateFlow(0L)
    private val sending = Mutex()

    @Synchronized
    fun current(owner: TimerOwner): FocusSession? =
        live.value?.session?.takeIf { it.target.owner == owner } ?: load(owner.key)?.let(owner::decode)

    fun watch(owner: TimerOwner): Flow<FocusSession?> =
        revision.map { current(owner) }.distinctUntilChanged().flowOn(Dispatchers.IO)

    @Synchronized
    fun start(
        target: TimeTarget,
        previous: FocusSession?,
        now: Long,
        date: Long,
        note: String? = null,
    ): Running {
        check(live.value == null)
        require(current(target.owner) == previous)
        val paused = previous?.copy(note = note ?: previous.note) ?: FocusSession(target, date)
        require(paused.target == target)
        val next = Running(paused.resume(now))
        persist(target.owner.key, paused.encode())
        live.value = next
        revision.value++
        return next
    }

    @Synchronized
    fun checkpoint(
        run: Running,
        now: Long,
    ) {
        if (live.value === run) persist(run.session.target.owner.key, run.session.pause(now).encode())
    }

    @Synchronized
    fun pause(
        run: Running,
        now: Long,
    ) {
        checkpoint(run, now)
        interrupt(run)
    }

    @Synchronized
    fun interrupt(run: Running) {
        if (live.value === run) {
            live.value = null
            revision.value++
        }
    }

    @Synchronized
    private fun remove(session: FocusSession) {
        require(!session.running && current(session.target.owner) == session)
        persist(session.target.owner.key, null)
        revision.value++
    }

    @Synchronized
    private fun reserve(
        session: FocusSession,
        note: String,
        at: Long,
    ): FocusSession {
        require(current(session.target.owner) == session)
        val prepared = session.prepare(note, at)
        persist(session.target.owner.key, prepared.encode())
        revision.value++
        return prepared
    }

    suspend fun discard(session: FocusSession) = sending.withLock { remove(session) }

    suspend fun enqueue(
        session: FocusSession,
        note: String,
        at: Long,
        deliver: suspend (FocusSession) -> Unit,
    ) {
        sending.withLock {
            val prepared = reserve(session, note, at)
            deliver(prepared)
            remove(prepared)
        }
    }
}

private var book: FocusBook? = null

@Synchronized
internal fun Context.focusBook(): FocusBook {
    book?.let { return it }
    val app = applicationContext
    val vault by lazy { Vault(app) }
    return FocusBook(
        { key -> vault.read("focus.$key") },
        { key, raw -> vault.update("focus.$key" to raw) },
    ).also { book = it }
}

fun Context.focusChanges(owner: TimerOwner) = focusBook().watch(owner)

suspend fun Context.pauseFocus(session: FocusSession) =
    withContext(Dispatchers.IO) {
        val timers = focusBook()
        val run = requireNotNull(timers.active.value)
        require(run.session == session)
        timers.pause(run, SystemClock.elapsedRealtime())
    }

fun Context.pauseProfileTimer(profile: String) {
    val timers = focusBook()
    timers.active.value?.takeIf { it.session.target.owner.profile == profile }?.let {
        timers.pause(it, SystemClock.elapsedRealtime())
    }
}

suspend fun Context.discardFocus(session: FocusSession) = withContext(Dispatchers.IO) { focusBook().discard(session) }

suspend fun Context.queueFocus(
    session: FocusSession,
    note: String,
    deliver: suspend (FocusSession) -> Unit,
) = withContext(Dispatchers.IO) { focusBook().enqueue(session, note, System.currentTimeMillis(), deliver) }
