// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import io.huly.android.nativebridge.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val staffRoles = setOf("USER", "MAINTAINER", "OWNER", "ADMIN")

internal fun liveMember(
    account: String,
    response: String,
): Membership {
    require(JSONObject(response).required("role") in staffRoles)
    return membership(account, response)
}

/** Use only the connected workspace for access decisions. No persisted membership or document fallback. */
class MemberSession internal constructor(
    private val active: Session,
    val user: Membership,
    val role: String,
) {
    fun query(request: Query): List<Record> {
        val response = active.read("findAll", request.parameters())
        return records(responseArray(response, "value").toString())
    }
}

suspend fun <T> Collaboration.checkMemberAccess(checks: suspend MemberSession.() -> T): T =
    withContext(Dispatchers.IO) {
        val live = checkNotNull(session.value)
        check(live.state() == "Active")
        val raw = live.read("getAccount", "[]")
        val member = liveMember(account, raw)
        val result = MemberSession(live, member, JSONObject(raw).required("role")).checks()
        check(session.value === live && live.state() == "Active")
        result
    }
