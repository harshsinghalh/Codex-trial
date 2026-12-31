package io.openworkspace.android.data

import io.openworkspace.android.auth.Session
import org.json.JSONArray
import org.json.JSONObject

data class VoiceTicket(val id: String, val language: String, val limit: Int)

class Voice(private val session: Session) {
    private val route = "/workspace-api/models/voice/sessions"
    private fun options() = json("use" to "chat.voice", "recognizers" to JSONArray().put("device"))
    fun available(): Boolean {
        val policy = session.call(Op.Voice, options(), true) as? JSONObject ?: throw InvalidReply()
        return policy.text("state") == "ready" && policy.text("engine") == "device"
    }
    private fun post(path: String, body: JSONObject) = session.authenticated(false) {
        session.wire.read(session.wire.request(path, it).post(body.body())) as? JSONObject ?: throw InvalidReply()
    }
    fun start(): VoiceTicket {
        val data = post(route, options().put("purpose", "input"))
        val id = data.string("session")
        if (!id.matches(Regex("[A-Za-z0-9_-]{1,256}")) || data.text("engine") != "device")throw InvalidReply()
        return VoiceTicket(id, data.string("language"), data.getInt("maxSeconds").also { require(it > 0) }.coerceAtMost(3600))
    }
    fun end(ticket: VoiceTicket, result: String, seconds: Double) {
        require(result in setOf("reviewed", "cancelled", "failed", "limit"))
        check(post("$route/${ticket.id}/end", json("outcome" to result, "seconds" to seconds.coerceIn(0.0, 3600.0))).text("ended") == ticket.id)
    }
}
