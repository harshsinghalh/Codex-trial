// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import androidx.compose.runtime.Stable
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.Session
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal const val ACTOR = "system:primarySocialId"
private const val LIMIT = 50

fun Record.attr(key: String): String = (JSONObject(json).opt(key) as? String).orEmpty()

fun Record.patch(fields: JSONObject) = Change(id, type, JSONObject(json).required("space"), fields.toString())

fun match(
    type: String,
    key: String,
    value: String,
): Query = Query(type, JSONObject().put(key, value).toString())

internal fun searchParameters(text: String): String =
    JSONArray()
        .put(JSONObject().put("query", text))
        .put(JSONObject().put("limit", LIMIT))
        .toString()

internal fun fulltext(raw: String): PersistentList<Record> {
    val results = JSONObject(raw).getJSONArray("docs")
    return (0 until results.length())
        .map { index ->
            val hit = results.getJSONObject(index)
            val doc = hit.getJSONObject("doc")
            val title =
                listOf("title", "shortTitle", "description").firstNotNullOfOrNull {
                    (hit.opt(it) as? String)?.takeIf(String::isNotBlank)
                }
            doc.record().let { it.copy(title = title ?: it.title) }
        }.toPersistentList()
}

fun groupEnvelope(
    changes: List<Change>,
    actor: String,
): String {
    require(changes.isNotEmpty() && changes.distinctBy { it.id }.size == changes.size)
    val txes = JSONArray()
    changes.forEach { txes.put(JSONObject(it.envelope(actor))) }
    return JSONObject()
        .put("_id", documentId())
        .put("_class", "core:class:TxApplyIf")
        .put("space", "core:space:Tx")
        .put("objectSpace", "core:space:Tx")
        .put("modifiedBy", actor)
        .put("modifiedOn", System.currentTimeMillis())
        .put("match", JSONArray())
        .put("notMatch", JSONArray())
        .put("txes", txes)
        .put("notify", true)
        .put("extraNotify", JSONArray())
        .toString()
}

fun Collaboration.cachedDraft(name: String): Flow<String?> =
    engine.filterNotNull().map { it.draft("user.$name") }.flowOn(Dispatchers.IO)

@Stable
class Collaboration internal constructor(
    val account: String,
    val data: WorkspaceData,
    private val pending: () -> Unit,
    private val db: () -> Engine,
    private val channel: () -> Session,
) {
    internal val engine = MutableStateFlow<Engine?>(null)
    internal val modelRevision = MutableStateFlow(0L)
    internal val session = MutableStateFlow<Session?>(null)

    suspend fun discardConflict(transaction: String) =
        withContext(Dispatchers.IO) {
            channel().discardConflict(db(), transaction)
            pending()
        }

    suspend fun commit(changes: List<Change>) =
        withContext(Dispatchers.IO) {
            val actor = actor()
            db().apply(groupEnvelope(changes, actor), true)
            pending()
        }

    suspend fun local(text: String): PersistentList<Record> =
        withContext(Dispatchers.IO) {
            records(db().search(text, LIMIT.toUInt()))
        }

    suspend fun remote(text: String): PersistentList<Record> =
        withContext(Dispatchers.IO) {
            val live = channel()
            if (live.state() != "Active")throw BridgeException.Network()
            fulltext(live.read("searchFulltext", searchParameters(text)))
        }

    suspend fun actor(): String =
        withContext(Dispatchers.IO) {
            val database = db()
            database.draft(ACTOR) ?: run {
                val info = JSONObject(channel().read("getAccount", "[]"))
                if (info.required("uuid") != account) throw SecurityException("Account mismatch")
                info.required("primarySocialId").also { database.saveDraft(ACTOR, it) }
            }
        }

    suspend fun issueNumber(project: String): Long =
        withContext(Dispatchers.IO) {
            channel().issueNumber(project, documentId(), actor(), System.currentTimeMillis())
        }

    suspend fun uploadVoice(
        id: String,
        audio: ByteArray,
    ) = withContext(Dispatchers.IO) { channel().uploadVoice(id, audio) }

    suspend fun audio(id: String): ByteArray = withContext(Dispatchers.IO) { channel().voiceBytes(id) }

    suspend fun previewPdf(
        attachment: Record,
        person: String,
        cache: java.io.File,
        open: suspend (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val database = db()
        val connection = channel()
        stagePdf(attachment, person, cache, { key, file, size ->
            connection.downloadNext(database, key, file.path, size.toULong()).toLong()
        }, open)
    }

    fun watch(request: Query): Flow<PersistentList<Record>> =
        channelFlow {
            engine.collectLatest { database ->
                if (database != null) {
                    kotlinx.coroutines.coroutineScope {
                        launch { database.observe(request).collect { send(it) } }
                        session.collectLatest refresh@{ live ->
                            if (live != null) {
                                try {
                                    live.refresh(database, request)
                                } catch (_: BridgeException.Network) {
                                    return@refresh
                                }
                            }
                        }
                    }
                }
            }
        }.flowOn(Dispatchers.IO)
}
