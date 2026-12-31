package io.openworkspace.android.editor

import io.openworkspace.android.auth.Session
import io.openworkspace.android.data.*
import org.json.JSONObject

const val PAGE = "/embed/editor?host=app"
const val PROTOCOL = "open-workspace.embed.v1"
class Document(val session: Session, val workspace: String, val file: Item, val readOnly: Boolean) {
    val origin = session.wire.origin.url
    fun grant(): Grant {
        val data = session.call(Op.Editor, json("fileId" to file.id, "access" to if (readOnly)"read" else null)) as JSONObject
        return Grant.parse(data, session.clientId, readOnly)
    }
}
class Grant private constructor(val token: String, val audience: String, val expires: Long, val access: String) {
    companion object {
        fun parse(data: JSONObject, client: String, readOnly: Boolean, now: Long = System.currentTimeMillis()): Grant {
            val expiration = data.getLong("expiresAt")
            val access = data.string("access")
            if (data.text("entry") != "editor" || data.text("page") != PAGE || data.text("audience") != "app:$client" ||
                access !in setOf("edit", "read") || (readOnly && access != "read") || expiration - now !in 1..610000L
            ) {
                throw InvalidReply()
            }
            return Grant(data.string("token"), data.string("audience"), expiration, access)
        }
    }
}
enum class Signal { Ready, Saved, Closed, Unsaved, Error }
class Bridge(val origin: String, val workspace: String, val id: String) {
    var ready = false
        private set
    var closing = false
        private set
    var ended = false
        private set
    private var opened = false
    private var active: Grant? = null
    private var revision = -1L
    fun receive(sender: String, main: Boolean, page: String?, raw: String): Signal? {
        if (ended || !main || sender != origin || page != origin + PAGE || raw.length > 8192)return null
        val obj = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return null
        }
        if (obj.text("protocol") != PROTOCOL)return null
        val res = obj.optJSONObject("resource")
        if (obj.has("resource") && (res == null || res.text("workspace") != workspace || res.text("type") != "drive.file" || res.text("id") != id))return null
        if (!ready) {
            if (obj.text("type") != "ready" || obj.text("entry") != "editor")return null
            ready = true
            return Signal.Ready
        }
        if (!opened)return null
        return when (obj.text("type")) {
            "saved" -> {
                val rev = obj.opt("revision") as? Number ?: return null
                if (res == null || rev.toLong() <= revision || rev.toLong().toDouble() != rev.toDouble())return null
                revision = rev.toLong()
                Signal.Saved
            }
            "closed" -> {
                if (!closing && res == null)return null
                ended = obj.opt("saved") as? Boolean ?: return null
                closing = false
                if (ended)Signal.Closed else Signal.Unsaved
            }
            "error" -> {
                if (obj.text("code") == null)return null
                closing = false
                Signal.Error
            }
            else -> null
        }
    }
    fun open(grant: Grant): JSONObject {
        check(ready && !ended && !opened && grant.expires > System.currentTimeMillis())
        opened = true
        active = grant
        return json("protocol" to PROTOCOL, "type" to "open", "token" to grant.token, "audience" to grant.audience)
    }
    fun renew(grant: Grant, now: Long = System.currentTimeMillis()): JSONObject {
        val previous = checkNotNull(active)
        check(ready && opened && !closing && !ended && previous.expires > now)
        require(grant.access == previous.access && grant.audience == previous.audience && grant.token != previous.token && grant.expires > previous.expires)
        active = grant
        return json("protocol" to PROTOCOL, "type" to "open", "token" to grant.token, "audience" to grant.audience)
    }
    fun close(): JSONObject? {
        if (!opened || closing || ended)return null
        closing = true
        return json("protocol" to PROTOCOL, "type" to "close")
    }
}
