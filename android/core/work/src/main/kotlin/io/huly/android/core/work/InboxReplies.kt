// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import android.content.Context
import io.huly.android.core.security.Vault
import org.json.JSONObject
import java.util.UUID

private const val REPLY_LIFETIME = 3600000L
private const val MAX_REPLIES = 32
private val replyGuard = Any()

internal fun Context.replyQueue(id: String): InboxReplies {
    val vault = Vault(this)
    val name = "reply.$id"
    return InboxReplies({ vault.read(name) }, { vault.update(name to it) })
}

internal class InboxReplies(
    private val read: () -> String?,
    private val write: (String?) -> Unit,
) {
    private fun current(now: Long): JSONObject {
        val replies = JSONObject(read() ?: "{}")
        val stale =
            replies
                .keys()
                .asSequence()
                .filter { key ->
                    val created = replies.optJSONObject(key)?.optLong("created") ?: 0L
                    created !in (now - REPLY_LIFETIME + 1)..now
                }.toList()
        stale.forEach(replies::remove)
        return replies
    }

    fun enqueue(
        id: String,
        text: String,
        now: Long,
        enabled: () -> Boolean,
    ): String? =
        synchronized(replyGuard) {
            val entries = current(now)
            if (enabled() && entries.length() < MAX_REPLIES) {
                val nonce = UUID.randomUUID().toString()
                entries.put(nonce, JSONObject().put("created", now).put("id", id).put("text", text))
                write(entries.toString())
                nonce
            } else {
                null
            }
        }

    // A retry after an ambiguous network write must not submit a second comment.
    fun take(
        nonce: String,
        now: Long,
    ): JSONObject? =
        synchronized(replyGuard) {
            val entries = current(now)
            val item = entries.remove(nonce) as? JSONObject
            write(if (entries.length() == 0) null else entries.toString())
            item
        }

    fun clear() = synchronized(replyGuard) { write(null) }
}
