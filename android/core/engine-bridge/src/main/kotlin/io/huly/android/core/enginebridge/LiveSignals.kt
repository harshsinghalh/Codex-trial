// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import androidx.compose.runtime.Stable
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.util.concurrent.atomic.AtomicLong

private const val RETRY_MS = 3000L
private const val TYPE_DURATION = 1500000000L

@Stable
class TypingSignal {
    private val changed = AtomicLong(Long.MIN_VALUE)

    fun edit(hasText: Boolean) {
        changed.set(if (hasText)System.nanoTime() else Long.MIN_VALUE)
    }

    internal fun active(): Boolean {
        val last = changed.get()
        return last != Long.MIN_VALUE && System.nanoTime() - last < TYPE_DURATION
    }
}

data class LiveSignals(
    val viewers: Int = 0,
    val typing: Int = 0,
)

fun Collaboration.signals(
    item: Record,
    signal: TypingSignal,
): Flow<LiveSignals> =
    channelFlow {
        session.collectLatest { live ->
            send(LiveSignals())
            if (live != null) {
                while (currentCoroutineContext().isActive) {
                    try {
                        if (live.state() == "Active") {
                            val active = observeRoom(live, item, signal) { send(it) }
                            if (!active)break
                        }
                    } catch (_: BridgeException) {
                        send(LiveSignals())
                    }
                    delay(RETRY_MS)
                }
            }
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

private suspend fun Collaboration.observeRoom(
    live: Session,
    item: Record,
    signal: TypingSignal,
    emit: suspend (LiveSignals) -> Unit,
): Boolean {
    val person = data.query(match("contact:class:Person", "personUuid", account)).firstOrNull()
    val channel = live.presence(item.id, item.type, actor(), person?.id) ?: return false
    channel.use {
        try {
            while (currentCoroutineContext().isActive) {
                val counts = channel.step(signal.active())
                emit(LiveSignals(counts.viewing.toInt(), counts.typing.toInt()))
            }
        } finally {
            channel.leave()
        }
    }
    return true
}
