// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import androidx.compose.runtime.Immutable
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Session
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import org.json.JSONObject

private const val IDENTITY = "system:workspaceMembership"

@Immutable
data class Membership(
    val account: String,
    val primary: String,
    val identities: PersistentSet<String>,
    val readOnly: Boolean,
)

internal fun membership(
    account: String,
    raw: String,
): Membership {
    val details = JSONObject(raw)
    if (details.required("uuid") != account) throw SecurityException("Account mismatch")
    val primary = details.required("primarySocialId")
    val ids = details.getJSONArray("socialIds")
    val actors = (0 until ids.length()).map { ids.getString(it) }.toPersistentSet().add(primary)
    return Membership(account, primary, actors, details.required("role") == "READONLYGUEST")
}

fun Collaboration.connectionChanged(
    channel: Session,
    state: String,
) {
    session.value = channel.takeIf { state == "Active" }
}

fun io.huly.android.nativebridge.Engine.cachedMembership(account: String): Membership? =
    draft(IDENTITY)?.let {
        membership(account, it)
    }

fun Collaboration.membership(): Flow<Membership?> =
    kotlinx.coroutines.flow
        .channelFlow<Membership?> {
            engine.collectLatest { db ->
                send(null)
                if (db != null) {
                    db.draft(IDENTITY)?.let { send(membership(account, it)) }
                    session.collectLatest { active ->
                        if (active != null) {
                            try {
                                val details = JSONObject(active.read("getAccount", "[]"))
                                val keep = listOf("uuid", "primarySocialId", "socialIds", "role")
                                val raw = JSONObject(details, keep.toTypedArray()).toString()
                                val value = membership(account, raw)
                                db.saveDraft(IDENTITY, raw)
                                db.saveDraft(ACTOR, value.primary)
                                send(value)
                            } catch (_: BridgeException.Network) {
                                // Reconnect will refresh the encrypted account record.
                            }
                        }
                    }
                }
            }
        }.distinctUntilChanged()
        .flowOn(Dispatchers.IO)
