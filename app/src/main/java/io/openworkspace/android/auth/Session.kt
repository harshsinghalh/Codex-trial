package io.openworkspace.android.auth

import io.openworkspace.android.data.*
import java.io.IOException
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

interface Store {
    fun read(slot: String): JSONObject?
    fun write(slot: String, data: JSONObject?)
}

private val privateSlots = listOf("client", "cursor", "attempt", "drafts", "push", "transfer", "grant")

private fun eraseOwner(store: Store, key: String) = synchronized(store) {
    if (store.read("grant")?.text("key") == key) {
        // Keep the ownership marker until the rest of the account has been removed.
        store.write("grant", json("key" to key, "rotating" to true))
        privateSlots.forEach { store.write(it, null) }
    }
}

private const val OAUTH = "/workspace-api/oauth/"
class Tokens(val access: String, val refresh: String, val expires: Long) {
    companion object {
        fun from(data: JSONObject, now: Long = System.currentTimeMillis()): Tokens {
            val ttl = data.getLong("expires_in")
            if (ttl !in 1..31536000L || data.string("token_type").lowercase() != "bearer" ||
                "read" !in data.string("scope").split(" ")
            ) {
                throw InvalidReply()
            }
            return Tokens(data.string("access_token"), data.string("refresh_token"), now + ttl * 1000)
        }
    }
}

class Login(private val store: Store, private val client: OkHttpClient, private val redirect: String, private val debug: Boolean) {
    fun probe(raw: String) = Origin.parse(raw, debug).also { Wire(it, client).probe() }

    @Synchronized fun begin(origin: Origin): Attempt {
        val prior = store.read("client")
        val id = if (prior?.text("origin") == origin.url && prior.text("redirect") == redirect) {
            prior.string("client")
        } else {
            Wire(origin, client).post(
                OAUTH + "register",
                json(
                    "client_name" to "Open Workspace Android",
                    "redirect_uris" to JSONArray().put(redirect),
                    "token_endpoint_auth_method" to "none",
                    "grant_types" to JSONArray().put("authorization_code").put("refresh_token")
                ).body()
            ).string("client_id").also {
                store.write("client", json("origin" to origin.url, "client" to it, "redirect" to redirect))
            }
        }
        return Attempt(origin, id, redirect).also {
            store.write(
                "attempt",
                json(
                    "origin" to origin.url,
                    "id" to id,
                    "state" to it.state,
                    "verifier" to it.verifier,
                    "started" to it.started
                )
            )
        }
    }

    @Synchronized fun cancel() = store.write("attempt", null)

    @Synchronized fun finish(raw: String): Session {
        val p = store.read("attempt") ?: throw InvalidReturn()
        val attempt = Attempt(
            Origin.parse(p.string("origin"), debug),
            p.string("id"),
            redirect,
            p.string("state"),
            p.string("verifier"),
            p.getLong("started")
        )
        val code = try {
            attempt.verify(raw)
        } catch (e: ConsentDenied) {
            cancel()
            throw e
        } catch (e: InvalidReturn) {
            if (System.currentTimeMillis() - attempt.started !in 0L..600000L) cancel()
            throw e
        }
        cancel()
        val wire = Wire(attempt.origin, client)
        val tokens = Tokens.from(
            wire.post(
                OAUTH + "token",
                form(
                    "grant_type" to "authorization_code",
                    "code" to code,
                    "client_id" to attempt.client,
                    "redirect_uri" to redirect,
                    "code_verifier" to attempt.verifier
                )
            )
        )
        return Session(wire, attempt.client, store, Proof.nonce(), tokens).also { it.persist() }
    }
    fun restore(): Session? {
        val d = synchronized(store) {
            val saved = store.read("grant") ?: return null
            if (saved.optBoolean("rotating")) {
                eraseOwner(store, saved.string("key"))
                return null
            }
            saved
        }
        return Session(
            Wire(Origin.parse(d.string("origin"), debug), client),
            d.string("id"),
            store,
            d.string("key"),
            Tokens("", d.string("refresh"), 0)
        )
    }
}
class Session(val wire: Wire, val clientId: String, private val store: Store, val key: String, initial: Tokens) {
    @Volatile private var tokens: Tokens? = initial
    val active get() = tokens != null

    @Volatile var allowed = emptySet<Op>()
        private set

    private fun invalidate() {
        tokens = null
        allowed = emptySet()
    }

    @Synchronized fun persist() {
        val pair = tokens ?: throw SessionLost()
        synchronized(store) {
            val saved = store.read("grant")
            if (saved != null && saved.text("key") != key) {
                invalidate()
                throw SessionLost()
            }
            store.write("grant", json("origin" to wire.origin.url, "id" to clientId, "key" to key, "refresh" to pair.refresh))
        }
    }

    private fun completeRotation(pair: Tokens) {
        synchronized(store) {
            val marker = store.read("grant")
            if (marker?.text("key") != key || !marker.optBoolean("rotating")) {
                invalidate()
                throw SessionLost()
            }
            tokens = pair
            try {
                persist()
            } catch (e: Exception) {
                invalidate()
                throw e
            }
        }
    }

    @Synchronized fun bearer(rejected: String? = null): String {
        val old = tokens ?: throw SessionLost()
        if (old.access != rejected && old.expires > System.currentTimeMillis() + 45000L) return old.access
        synchronized(store) {
            val saved = store.read("grant")
            if (saved?.text("key") != key || saved.text("refresh") != old.refresh) {
                invalidate()
                throw SessionLost()
            }
            // The previous refresh token is never persisted while the outcome is unknown.
            store.write("grant", json("key" to key, "rotating" to true))
        }
        val next = try {
            Tokens.from(wire.post(OAUTH + "token", form(
                "grant_type" to "refresh_token", "client_id" to clientId, "refresh_token" to old.refresh
            )))
        } catch (e: Exception) {
            if (e is java.net.UnknownHostException || e is java.net.ConnectException ||
                e is java.net.NoRouteToHostException || e is javax.net.ssl.SSLHandshakeException
            ) {
                completeRotation(old)
                throw e
            }
            clear()
            throw SessionLost()
        }
        if (next.refresh == old.refresh) {
            clear()
            throw SessionLost()
        }
        completeRotation(next)
        return next.access
    }

    @Synchronized fun clear() {
        invalidate()
        eraseOwner(store, key)
    }
    fun logout(): Boolean {
        val old = synchronized(this) { tokens?.refresh.also { clear() } } ?: return false
        return try {
            wire.post(OAUTH + "revoke", form("token" to old, "client_id" to clientId))
            true
        } catch (_: IOException) {
            false
        } catch (_: org.json.JSONException) {
            false
        }
    }
    fun <T> authenticated(readOnly: Boolean, action: (String) -> T): T {
        val first = bearer()
        try {
            return action(first).also { if (!active) throw SessionLost() }
        } catch (e: Failure) {
            if (e.status != 401)throw e
            if (!readOnly) {
                clear()
                throw SessionLost()
            }
            val next = bearer(first)
            try {
                return action(next).also { if (!active) throw SessionLost() }
            } catch (retry: Failure) {
                if (retry.status == 401) {
                    clear()
                    throw SessionLost()
                }
                throw retry
            }
        }
    }
    fun discover(): Set<Op> {
        val ops = Op.entries.chunked(28).flatMap { batch ->
            val path = "/workspace-api/capabilities?ids=" + batch.joinToString(",") { it.id }
            val entries = authenticated(true) { wire.read(wire.request(path, it)) } as? JSONArray ?: throw InvalidReply()
            supported(entries).filter { it in batch }
        }.toSet()
        if (Op.Organization !in ops)throw WrongServer()
        synchronized(this) {
            if (!active) throw SessionLost()
            allowed = ops
        }
        return ops
    }
    fun call(op: Op, input: JSONObject = JSONObject(), safe: Boolean = false, key: String? = null): Any {
        if (op !in allowed)throw Failure(403, "not_enabled")
        require(op.requiredKeys.all { input.has(it) && !input.isNull(it) })
        return authenticated(safe) { access ->
            val req = wire.request("/workspace-api/capabilities/" + op.id, access).post(input.body())
            if (key != null)req.header("Idempotency-Key", key)
            wire.read(req)
        }
    }
}
