package io.openworkspace.android.live

import io.openworkspace.android.auth.*
import io.openworkspace.android.data.*
import kotlin.random.Random
import kotlinx.coroutines.*
import okhttp3.*
import org.json.*

class EventWindow(private val capacity: Int = 512) {
    private val seen = LinkedHashSet<String>()

    @Synchronized fun accept(id: String): Boolean {
        if (id.isBlank() || id.length > 512 || !seen.add(id))return false
        if (seen.size > capacity) seen.remove(seen.first())
        return true
    }
}

class Live(
    private val session: Session,
    private val store: Store,
    private val status: (String) -> Unit,
    private val invalidate: () -> Unit,
    private val expired: () -> Unit
) {
    private val seen = EventWindow()
    private var job: Job? = null
    fun stop() {
        job?.cancel()
        job = null
    }
    fun start(scope: CoroutineScope) {
        if (job?.isActive == true)return
        job = scope.launch(Dispatchers.IO) {
            var failures = 0
            var refresh: Job? = null
            var rejected: String? = null
            var rejectedOnce = false
            fun reload() {
                if (refresh?.isActive != true) {
                    refresh = launch {
                        delay(850)
                        invalidate()
                    }
                }
            }
            while (isActive && session.active) {
                try {
                    status(if (failures == 0)"Connecting" else "Reconnecting")
                    if (rejected != null && rejectedOnce) {
                        status("Refresh manually")
                        return@launch
                    }
                    if (rejected != null) rejectedOnce = true
                    val token = session.bearer(rejected)
                    rejected = null
                    val resume = store.read("cursor")?.takeIf { it.text("key") == session.key }?.text("id")
                    val req = session.wire.request("/workspace-api/live", token).header("Sec-WebSocket-Protocol", PROTOCOL).build()
                    val messages = kotlinx.coroutines.channels.Channel<String>(128)
                    val ws = session.wire.client.newWebSocket(
                        req,
                        object : WebSocketListener() {
                            override fun onOpen(webSocket: WebSocket, response: Response) {
                                if (response.header("Sec-WebSocket-Protocol") != PROTOCOL) {
                                    messages.close()
                                    return
                                }
                                webSocket.send(json("type" to "subscribe", "types" to JSONArray().put("*"), "after" to resume).toString())
                                messages.trySend("connected")
                            }
                            override fun onMessage(webSocket: WebSocket, text: String) {
                                if (text.length > 262144 || messages.trySend(text).isFailure)messages.close()
                            }
                            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                                if (response?.code == 401) messages.trySend("rotate")
                                messages.close()
                            }
                            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                                messages.close()
                            }
                            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                                messages.close()
                            }
                        }
                    )
                    try {
                        for (raw in messages) {
                            if (!session.active)break
                            if (raw == "connected") {
                                status("Live")
                                reload()
                                continue
                            }
                            if (raw == "rotate") {
                                rejected = token
                                break
                            }
                            val msg = JSONObject(raw)
                            when (msg.text("type")) {
                                "event" -> {
                                    val event = msg.getJSONObject("event")
                                    if (event.text("specversion") != "1.0")continue
                                    val id = event.string("id")
                                    if (!seen.accept(id))continue
                                    synchronized(store) { if (session.active)store.write("cursor", json("id" to id, "key" to session.key)) }
                                    rejectedOnce = false
                                    failures = 0
                                    reload()
                                }
                                "reset" -> {
                                    synchronized(store) { if (session.active)store.write("cursor", null) }
                                    reload()
                                    break
                                }
                                "error" -> {
                                    when (msg.text("code")) {
                                        "not_authenticated", "unauthenticated" -> rejected = token
                                        "permission_denied", "forbidden" -> {
                                            status("Refresh manually")
                                            return@launch
                                        }
                                    }
                                    break
                                }
                            }
                        }
                    } finally {
                        ws.cancel()
                        messages.cancel()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: SessionLost) {
                    expired()
                    return@launch
                } catch (_: Exception) { /* Never surface server frames or credentials. */ }
                if (failures >= 7) {
                    status("Refresh manually")
                    return@launch
                }
                status("Reconnecting")
                delay(Random.nextLong(500L, 1000L shl failures.coerceAtMost(5)))
                failures++
            }
        }
    }
    companion object {
        const val PROTOCOL = "open-workspace.live.v1"
    }
}

object DeviceRegistration {
    fun register(session: Session, token: String, appId: String): String {
        require(token.isNotBlank() && appId.isNotBlank())
        return (session.call(Op.RegisterDevice, json("service" to "fcm", "token" to token, "appId" to appId)) as JSONObject).string("id")
    }
    fun remove(session: Session, id: String) {
        require((session.call(Op.UnregisterDevice, json("device" to id)) as JSONObject).string("id") == id)
    }
    fun notification(raw: String?, workspace: String): String? {
        if (raw == null || raw.length !in 1..8192 || workspace.isBlank())return null
        val payload = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (payload.opt("v") != 1 || payload.text("kind") != "notification" || payload.text("workspace") != workspace)return null
        return payload.text("notification")?.takeIf { it.length <= 512 && it.none { ch -> ch.isISOControl() } }
    }
    fun accepts(data: Map<String, String>, workspace: String) = notification(data["ow"], workspace) != null
}
