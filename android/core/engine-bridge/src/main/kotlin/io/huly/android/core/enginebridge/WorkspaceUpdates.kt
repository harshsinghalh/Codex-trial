// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import kotlinx.coroutines.CancellationException

/** Allocate before dispatch. Network I/O never holds the lock on the encrypted profile index. */
internal class WorkspaceUpdates {
    private val latest = mutableMapOf<String, Any>()
    private val active = mutableSetOf<Access>()

    /** Only short, local operations run under this guard. A new login invalidates even an identical profile. */
    inner class Access(
        val key: String,
        private val ticket: Any?,
    ) {
        fun ensureCurrent() = current { Unit }

        fun <T> current(read: () -> T): T =
            synchronized(this@WorkspaceUpdates) {
                if (this !in active || (ticket != null && latest[key] !== ticket)) {
                    throw CancellationException("Inactive workspace request")
                }
                read()
            }
    }

    @Synchronized
    fun <T> replace(
        key: String,
        write: () -> T,
    ): T {
        latest.remove(key)
        active.removeAll { it.key == key }
        return write()
    }

    fun <T> access(
        key: String,
        ticket: Any? = null,
        action: Access.() -> T,
    ): T {
        val access = Access(key, ticket)
        synchronized(this) { active.add(access) }
        return try {
            access.action()
        } finally {
            synchronized(this) { active.remove(access) }
        }
    }

    @Synchronized
    fun <T> prepare(
        key: String,
        fetch: Access.() -> T,
        persist: (T) -> Unit,
    ): () -> T {
        val ticket = Any()
        latest[key] = ticket
        var started = false
        return {
            synchronized(this) {
                if (started || latest[key] !== ticket) throw CancellationException("Inactive workspace request")
                started = true
            }
            try {
                access(key, ticket) {
                    val result = fetch()
                    current { persist(result) }
                    result
                }
            } finally {
                synchronized(this) { latest.remove(key, ticket) }
            }
        }
    }
}
