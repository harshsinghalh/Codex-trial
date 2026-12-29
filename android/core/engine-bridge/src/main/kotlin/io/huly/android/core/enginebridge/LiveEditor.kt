// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.EditorChannel
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.Session
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val POLL = 50u
private const val RETRY = 2000L
private const val MAX_QUEUED_EDITS = 256

class LiveEditor(
    private val profile: Profile,
) {
    val state = MutableStateFlow(EditorFrame(""))
    private val current = MutableStateFlow<Record?>(null)
    private val edits = Channel<Pair<Record, EditorAction>>(MAX_QUEUED_EDITS)
    private val cursor = AtomicReference<Selection?>(null)
    private val dirty = AtomicBoolean(false)

    fun select(record: Record?) {
        if (record?.id != current.value?.id) {
            state.value = EditorFrame(record?.id.orEmpty())
            cursor.set(null)
            current.value = record
        }
    }

    fun submit(action: EditorAction) {
        val record = current.value ?: return
        if (action is EditorAction.Structure && action.document != null && action.document != record.id) return
        if (action is EditorAction.Cursor) {
            cursor.set(action.selection)
        } else if (!edits.trySend(record to action).isSuccess) {
            state.update { it.copy(problem = "Editing queue full. Copy your recent input before reopening.") }
        }
    }

    suspend fun local(engine: Engine) =
        kotlinx.coroutines.coroutineScope {
            launchEdits(engine)
            current.collectLatest { if (it != null) load(engine, it) }
        }

    private fun kotlinx.coroutines.CoroutineScope.launchEdits(engine: Engine) =
        launch {
            for ((record, action) in edits) {
                flow {
                    val snapshot = engine.snapshot(record)
                    action.commit(engine, record.blobKey, snapshot)
                    dirty.set(true)
                    load(engine, record, (action as? EditorAction.Structure)?.clear)
                    emit(Unit)
                }.catch {
                    if (action is EditorAction.Replace) {
                        engine.saveDraft("conflict.${record.blobKey}.${action.block}", action.after)
                    }
                    load(engine, record)
                    val reason =
                        if (action is EditorAction.Replace) {
                            "Edit conflict. Your text was kept in encrypted drafts."
                        } else {
                            "Could not apply the change. Check the current block and try again."
                        }
                    update(record) { copy(problem = reason) }
                }.collect {}
            }
        }

    private fun load(
        engine: Engine,
        record: Record,
        cleared: EditorAction.Replace? = null,
    ) {
        val next = engine.snapshot(record)
        update(record) {
            val receipt = cleared?.let { ConsumedCommand(it.block, it.before, next.head) } ?: consumed
            if (next.head < head) {
                copy(consumed = receipt)
            } else {
                copy(root = next.root, head = next.head, confirmed = next.confirmed, consumed = receipt)
            }
        }
    }

    private fun update(
        record: Record,
        change: EditorFrame.() -> EditorFrame,
    ) {
        state.update { if (it.document == record.id) it.change() else it }
    }

    suspend fun online(
        session: Session,
        engine: Engine,
    ) {
        current.collectLatest { record ->
            if (record == null) return@collectLatest
            val source = JSONObject(record.json).opt(record.editorField) as? String
            while (currentCoroutineContext().isActive) {
                try {
                    session.joinEditor(engine, record.type, record.id, record.editorField, source).use { channel ->
                        update(record) { copy(connected = true, writable = channel.writable()) }
                        dirty.set(true)
                        exchange(engine, record, channel)
                    }
                } catch (_: BridgeException.Rejected) {
                    update(record) { copy(writable = false, problem = "The server rejected the edit.") }
                    return@collectLatest
                } catch (_: BridgeException) {
                    delay(RETRY)
                } finally {
                    update(record) { copy(connected = false, peers = persistentListOf()) }
                }
            }
        }
    }

    private suspend fun exchange(
        engine: Engine,
        record: Record,
        channel: EditorChannel,
    ) {
        val identity =
            JSONObject()
                .put("id", profile.account)
                .put("name", profile.label)
                .put("color", cursorColor(profile.account))
                .toString()
        while (currentCoroutineContext().isActive) {
            if (channel.writable() && dirty.getAndSet(false)) channel.flushPending()
            cursor.getAndSet(null)?.let { selection ->
                state.value.root?.find(selection.block)?.takeIf { it.kind == "text" }?.let {
                    channel.publishCursor(it.path, selection.anchor.toUInt(), selection.head.toUInt(), identity)
                }
            }
            val event = channel.receive(POLL)?.let(::JSONObject) ?: continue
            when (event.optString("event")) {
                "document", "applied" -> load(engine, record)
                "cursors" -> update(record) { mergePeers(event.getJSONArray("peers")) }
            }
        }
    }
}

private fun Engine.snapshot(record: Record): EditorFrame {
    val result = editorSnapshot(record.blobKey, record.editorField)
    return EditorFrame(record.id, markup(result.tree), result.head, result.acknowledged)
}

private val palette =
    listOf(
        "#72a6ff",
        "#4dddc2",
        "#f4b740",
        "#ed83ae",
        "#b999ff",
        "#ff967a",
        "#afce51",
        "#3fcbf1",
        "#fa93ec",
        "#6bdf88",
        "#ffa95c",
        "#7fbcff",
    )

fun cursorColor(id: String): String = palette[Math.floorMod(id.hashCode(), palette.size)]

internal fun EditorFrame.mergePeers(values: JSONArray): EditorFrame {
    val active = peers.associateBy { it.client }.toMutableMap()
    for (i in 0 until values.length()) {
        val item = values.getJSONObject(i)
        val id = item.getString("client")
        val clock = item.getLong("clock")
        if ((active[id]?.clock ?: -1) > clock) continue
        val from = item.optJSONObject("anchor")
        val to = item.optJSONObject("head")
        if (from == null || to == null || from.getString("key") != to.getString("key")) {
            active.remove(id)
        } else {
            val selection = Selection(from.getString("key"), from.getInt("index"), to.getInt("index"))
            active[id] = Peer(id, clock, item.optString("name"), selection)
        }
    }
    return copy(peers = active.values.toPersistentList())
}
