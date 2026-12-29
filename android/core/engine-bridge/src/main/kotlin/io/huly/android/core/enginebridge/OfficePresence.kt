// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import org.json.JSONObject

private const val PARTICIPANT = "love:class:ParticipantInfo"
private const val INTERVAL = 15000L
private const val PAGE = 250

/** Love uses transient records. Never merge snapshots into a persistent document window. */
internal fun participantSnapshot(read: (Query) -> String): PersistentList<Record> {
    val rows = mutableListOf<Record>()
    var cursor = ""
    do {
        val where = JSONObject()
        if (cursor.isNotBlank()) where.put("_id", JSONObject().put("\$gt", cursor))
        val request = Query(PARTICIPANT, where.toString(), """{"sort":{"_id":1},"limit":$PAGE}""")
        val next = records(responseArray(read(request), "value").toString())
        require(next.all { it.type == PARTICIPANT })
        rows.addAll(next)
        if (next.size < PAGE) break
        val last = next.last().id
        check(last > cursor)
        cursor = last
    } while (true)
    return rows.toPersistentList()
}

fun Collaboration.officePresence(): Flow<PersistentList<Record>?> =
    channelFlow<PersistentList<Record>?> {
        session.collectLatest { active ->
            send(null)
            if (active != null) {
                while (currentCoroutineContext().isActive) {
                    flow {
                        emit(participantSnapshot { active.read("findAll", it.parameters()) })
                    }.catch { send(null) }.collect { if (session.value === active) send(it) }
                    delay(INTERVAL)
                }
            }
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)
