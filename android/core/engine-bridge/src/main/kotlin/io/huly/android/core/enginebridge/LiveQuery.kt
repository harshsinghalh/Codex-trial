// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.Observer
import io.huly.android.nativebridge.Session
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

@androidx.compose.runtime.Immutable
data class Record(
    val id: String,
    val type: String,
    val title: String,
    val json: String,
)

@androidx.compose.runtime.Immutable
data class Query(
    val type: String,
    val filter: String = "{}",
    val options: String = """{"limit":100}""",
) {
    fun parameters(): String =
        JSONArray()
            .put(type)
            .put(JSONObject(filter))
            .put(JSONObject(options))
            .toString()
}

private val ids = AtomicLong()
private val names = listOf("title", "name", "label", "identifier", "subject", "message", "description")

internal fun JSONObject.record(): Record {
    val id = required("_id")
    val title = names.firstNotNullOfOrNull { (opt(it) as? String)?.takeIf(String::isNotBlank) } ?: id
    return Record(id, required("_class"), title, toString())
}

fun records(raw: String): PersistentList<Record> {
    val page = JSONArray(raw)
    return (0 until page.length()).map { page.getJSONObject(it).record() }.toPersistentList()
}

internal fun PersistentList<Record>.patch(raw: String): PersistentList<Record> {
    val items = builder()
    val updates = JSONArray(raw)
    for (i in 0 until updates.length()) {
        val event = updates.getJSONObject(i)
        val index = event.optInt("index")
        when (event.getString("kind")) {
            "Added" -> items.add(index, event.getJSONObject("row").record())
            "Updated" -> items[index] = event.getJSONObject("row").record()
            "Moved" -> items.add(event.getInt("to"), items.removeAt(event.getInt("from")))
            "Removed" -> check(items.removeAt(index).id == event.getString("id"))
            else -> error("Unknown subscription event")
        }
    }
    return items.build()
}

fun Engine.observe(query: Query): Flow<PersistentList<Record>> =
    callbackFlow {
        val watch = ids.incrementAndGet().toULong()
        val guard = Any()
        var current = persistentListOf<Record>()
        val listener =
            object : Observer {
                override fun changed(
                    id: ULong,
                    patches: String,
                ) {
                    synchronized(guard) {
                        check(id == watch)
                        current = current.patch(patches)
                        trySend(current)
                    }
                }
            }
        synchronized(guard) {
            current = records(follow(watch, query.type, query.filter, query.options, listener))
            trySend(current)
        }
        awaitClose { unfollow(watch) }
    }.conflate().flowOn(Dispatchers.IO)

internal fun responseArray(
    raw: String,
    property: String,
): JSONArray = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).getJSONArray(property)

fun Session.refresh(
    engine: Engine,
    query: Query,
) {
    refreshCache(engine, query.type, query.filter, query.options)
}

fun Session.synchronize(engine: Engine) {
    val transactions = responseArray(read("loadModel", "[0,null]"), "transactions")
    engine.loadModel(transactions.toString())
    flush(engine)
}

private const val BATCH = 50u

fun Session.flush(engine: Engine) {
    while (drain(engine, BATCH) == BATCH) {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
    }
}
