// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

private const val BATCH = 250
private val opening = Mutex()

internal suspend fun existingDirect(
    account: String,
    peer: String,
    fetch: suspend (Query) -> List<Record>,
): String? {
    require(account.isNotBlank() && peer.isNotBlank() && account != peer)
    val expected = setOf(account, peer)
    var cursor = ""
    do {
        val filter = JSONObject()
        if (cursor.isNotEmpty()) filter.put("_id", JSONObject().put("\$gt", cursor))
        val options = """{"sort":{"_id":1},"limit":$BATCH}"""
        val rows = fetch(Query(DIRECT, filter.toString(), options))
        val room = rows.firstOrNull { it.type == DIRECT && it.members() == expected }
        if (room != null) return room.id
        if (rows.size < BATCH) break
        val last = rows.last().id
        check(last > cursor)
        cursor = last
    } while (true)
    return null
}

suspend fun Collaboration.directRoom(peer: String): String =
    opening.withLock {
        existingDirect(account, peer, data::query) ?: chatSpace(account, "", true, peer).also { data.write(it) }.id
    }
