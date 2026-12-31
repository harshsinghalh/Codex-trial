package io.openworkspace.android

import io.openworkspace.android.auth.*
import io.openworkspace.android.data.*
import io.openworkspace.android.editor.*
import io.openworkspace.android.live.*
import io.openworkspace.android.transfer.Tus
import java.io.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class MemoryStore : Store {
    val data = mutableMapOf<String, String>()

    @Synchronized override fun read(slot: String) = data[slot]?.let { JSONObject(it) }

    @Synchronized override fun write(slot: String, data: JSONObject?) {
        if (data == null)this.data.remove(slot)else this.data[slot] = data.toString()
    }
}
const val CALLBACK = "io.openworkspace.android.debug://oauth/callback"

class SecurityTest {
    val origin = Origin.parse("https://test.invalid")
    val attempt = Attempt(origin, "id", CALLBACK, "expected")
    val valid = "$CALLBACK?state=expected&iss=https%3A%2F%2Ftest.invalid&code=ok"

    @Test fun normalize() {
        assertEquals(origin, Origin.parse(" HTTPS://TEST.invalid:443/ "))
    }

    @Test fun denyInsecure() {
        for (s in listOf(
            "http://test.invalid", "http://127.0.0.1:4999", "ftp://site", "https://a@b", "https://a\\b", "https://a/path",
            "https://a/%2e", "https://a#b", "https://a?x", "https://a:0", "https://127.1", "https://01.2.3.4", "https://a.", "https://a\nb"
        )) {
            assertThrows(s, BadAddress::class.java) { Origin.parse(s) }
        }
    }

    @Test fun debugLoopbackOnly() {
        assertEquals("http://127.0.0.1:4999", Origin.parse("http://127.0.0.1:4999", true).url)
        assertThrows(BadAddress::class.java) { Origin.parse("http://10.0.2.2:4999", true) }
    }

    @Test fun rejectPathConfusion() {
        for (p in listOf("//other", "/../admin", "/x/%2e%2e/admin", "/path#fragment", "file:///tmp")) {
            assertThrows(IllegalArgumentException::class.java) { origin.endpoint(p) }
        }
    }

    @Test fun pkceRfc7636() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", Proof.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }

    @Test fun freshState() {
        assertEquals(2048, (1..2048).map { Proof.nonce() }.toSet().size)
    }

    @Test fun authorizeWithoutSecret() {
        val url = attempt.authorization()
        assertFalse(url.toString().contains(attempt.verifier))
        assertEquals("S256", url.queryParameter("code_challenge_method"))
        assertEquals(CALLBACK, url.queryParameter("redirect_uri"))
    }

    @Test fun callback() {
        assertEquals("ok", attempt.verify(valid))
    }

    @Test fun duplicateAndSpoofedCallback() {
        for (raw in listOf(
            valid + "&code=x", valid + "&%73tate=x", valid + "#x", valid.replace("expected", "guess"), valid.replace("test.invalid", "attacker"),
            valid.replace("/callback", "/callback/"), valid + "&error=no", valid.replace("=ok", "=%99%00"), valid.replace("=ok", "=")
        )) {
            assertThrows(InvalidReturn::class.java) { attempt.verify(raw) }
        }
    }

    @Test fun expired() {
        assertThrows(InvalidReturn::class.java) { attempt.verify(valid, attempt.started + 600001) }
    }

    @Test fun denial() {
        assertThrows(ConsentDenied::class.java) { attempt.verify(valid.replace("code=ok", "error=access_denied")) }
    }

    @Test fun tokenValidation() {
        val reply = json("token_type" to "bearer", "refresh_token" to "r", "access_token" to "a", "scope" to "read", "expires_in" to 3600)
        assertEquals(3600000, Tokens.from(reply, 0).expires)
        assertThrows(InvalidReply::class.java) { Tokens.from(reply.put("scope", "write")) }
    }
    val requests = AtomicInteger()
    val store = MemoryStore()
    fun session(reply: String = """{"access_token":"next","refresh_token":"new","scope":"read write","expires_in":3600,"token_type":"bearer"}"""): Session {
        val http = httpClient().newBuilder().addInterceptor {
            requests.incrementAndGet()
            Response.Builder().protocol(Protocol.HTTP_1_1).code(200).message("ok").request(it.request())
                .body(reply.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return Session(Wire(origin, http), "test", store, "key", Tokens("first", "old", 0)).also { it.persist() }
    }

    @Test fun concurrentRefresh() {
        val s = session()
        val pool = Executors.newFixedThreadPool(12)
        try {
            val reads = (1..100).map { pool.submit(Callable { s.bearer() }) }
            assertTrue(reads.all { it.get(5, TimeUnit.SECONDS) == "next" })
            assertEquals(1, requests.get())
            assertEquals("new", store.read("grant")!!.string("refresh"))
            assertFalse(store.read("grant").toString().contains("next"))
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun invalidRefreshDestroysGrant() {
        val s = session("invalid")
        assertThrows(SessionLost::class.java) { s.bearer() }
        assertNull(store.read("grant"))
    }

    @Test fun noCrossAccountReplay() {
        val s = session()
        store.write("grant", json("key" to "another"))
        assertThrows(SessionLost::class.java) { s.bearer() }
        s.clear()
        assertEquals("another", store.read("grant")!!.string("key"))
        assertEquals(0, requests.get())
    }

    @Test fun noMutationReplay() {
        val s = session()
        var calls = 0
        assertThrows(SessionLost::class.java) {
            s.authenticated(false) {
                calls++
                throw Failure(401, "denied")
            }
        }
        assertEquals(1, calls)
        assertFalse(s.active)
    }

    @Test fun beforeDiscovery() {
        assertThrows(Failure::class.java) { session().call(Op.Files) }
        assertEquals(0, requests.get())
    }

    @Test fun versionAndState() {
        val row = json("id" to Op.Messages.id, "version" to 2, "channels" to JSONArray().put("http"), "availability" to json("state" to "ready"))
        val items = JSONArray().put(row)
        assertEquals(setOf(Op.Messages), supported(items))
        row.put("version", 1)
        assertTrue(supported(items).isEmpty())
        row.put("version", 2).put("availability", json("state" to "disabled"))
        assertTrue(supported(items).isEmpty())
        row.put("availability", json("state" to "ready")).put("channels", JSONArray().put("rpc"))
        assertTrue(supported(items).isEmpty())
    }

    @Test fun noForeignWireCall() {
        val wire = session().wire
        assertThrows(WrongServer::class.java) { wire.execute(okhttp3.Request.Builder().url("https://test.invalid.evil/").build()) { it.code } }
        assertEquals(0, requests.get())
    }
    val grant = json(
        "entry" to "editor",
        "page" to PAGE,
        "audience" to "app:test",
        "access" to "read",
        "token" to "temporary",
        "expiresAt" to System.currentTimeMillis() + 60000
    )

    @Test fun audience() {
        assertThrows(InvalidReply::class.java) { Grant.parse(grant, "other", true) }
    }

    @Test fun noReadEscalation() {
        assertThrows(InvalidReply::class.java) { Grant.parse(grant.put("access", "edit"), "test", true) }
    }

    @Test fun grantExpiry() {
        assertThrows(InvalidReply::class.java) { Grant.parse(grant.put("expiresAt", 1), "test", true) }
    }
    val bridge = Bridge(origin.url, "org", "file")
    val ready = json("protocol" to PROTOCOL, "type" to "ready", "entry" to "editor").toString()
    fun incoming(raw: String) = bridge.receive(origin.url, true, origin.url + PAGE, raw)

    @Test fun bridgeIsolation() {
        assertNull(bridge.receive(origin.url, false, origin.url + PAGE, ready))
        assertNull(bridge.receive(origin.url + "x", true, origin.url + PAGE, ready))
        assertNull(bridge.receive(origin.url, true, origin.url + "/embed/editor", ready))
        assertNull(incoming(ready + " ".repeat(8192)))
        assertFalse(bridge.ready)
    }

    @Test fun bridgeHandshake() {
        assertNull(bridge.close())
        assertEquals(Signal.Ready, incoming(ready))
        assertEquals("open", bridge.open(Grant.parse(grant, "test", true)).string("type"))
        val resource = json("type" to "drive.file", "workspace" to "org", "id" to "other")
        val event = json("protocol" to PROTOCOL, "type" to "saved", "resource" to resource, "revision" to 2)
        assertNull(incoming(event.toString()))
        resource.put("id", "file")
        assertEquals(Signal.Saved, incoming(event.toString()))
        assertNull(incoming(event.toString()))
        assertNotNull(bridge.close())
        assertEquals(Signal.Unsaved, incoming(event.put("type", "closed").put("saved", false).toString()))
        assertFalse(bridge.ended)
        assertNotNull(bridge.close())
        assertEquals(Signal.Closed, incoming(event.put("saved", true).toString()))
        assertNull(incoming(ready))
    }

    @Test fun tusPath() {
        assertEquals("/workspace-api/uploads/a", Tus.path("a", "/workspace-api/uploads/a"))
        for (value in listOf("//other", "/workspace-api/uploads/b", "https://other/"))assertThrows(InvalidReply::class.java) { Tus.path("a", value) }
    }

    @Test fun tusChunk() {
        assertEquals(2 * 1024 * 1024, Tus.chunk(1024, 0, 5000000))
        assertEquals(11, Tus.chunk(1024, 1024, 1035))
        for (bad in listOf(0L, 16777217L, -5L))assertThrows(InvalidReply::class.java) { Tus.chunk(bad, 0, 2048) }
        assertThrows(InvalidReply::class.java) { Tus.chunk(1024, 1025, 2050) }
    }

    @Test fun streamingHash() {
        assertEquals(3L to "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Tus.digest("abc".byteInputStream()))
    }

    @Test fun liveDedup() {
        val window = EventWindow()
        for (i in 1..50000) {
            assertTrue(window.accept(i.toString()))
            assertFalse(window.accept(i.toString()))
        }
        assertTrue(window.accept("1"))
        assertFalse(window.accept(""))
    }

    @Test fun linkIsolation() {
        val host = "https://team.example"
        assertEquals("file-2", fileFromLink("$host/d/file-2", host))
        for (bad in listOf("$host.evil/d/file", "$host/d/../x", "$host/d/%2F", "$host/d/id?next=x", "$host/d/id#url")) {
            assertNull(fileFromLink(bad, host))
        }
        assertNull(fileFromLink("http://team.example/d/id", "http://team.example"))
    }

    @Test fun renewal() {
        incoming(ready)
        val old = Grant.parse(grant, "test", true)
        bridge.open(old)
        assertThrows(IllegalArgumentException::class.java) { bridge.renew(old) }
        grant.put("token", "new").put("expiresAt", old.expires + 60000)
        val fresh = Grant.parse(grant, "test", true)
        assertThrows(IllegalStateException::class.java) { bridge.renew(fresh, old.expires) }
        assertThrows(IllegalArgumentException::class.java) { bridge.renew(Grant.parse(grant.put("access", "edit"), "test", false)) }
        assertEquals("new", bridge.renew(fresh).string("token"))
        bridge.close()
        assertThrows(IllegalStateException::class.java) { bridge.renew(fresh) }
    }

    @Test fun draftIsolation() {
        val store = MemoryStore()
        store.write("grant", json("key" to "a"))
        val drafts = Drafts(store)
        drafts.update("a", "room", null, "private")
        drafts.update("a", "room", "reply", "reply draft")
        assertNull(drafts.get("b", "room", null))
        assertNull(drafts.get("a", "other", null))
        assertEquals("private", drafts.get("a", "room", null))
        drafts.update("a", "room", null, null)
        assertNull(drafts.get("a", "room", null))
        assertEquals("reply draft", drafts.get("a", "room", "reply"))
        store.write("grant", null)
        assertThrows(IllegalStateException::class.java) { drafts.update("a", "room", null, "late") }
    }

    @Test fun minimizedPayload() {
        val raw = json("v" to 1, "workspace" to "a", "kind" to "notification", "notification" to "id", "link" to "javascript:void(0)")
        assertEquals("id", DeviceRegistration.notification(raw.toString(), "a"))
        assertNull(DeviceRegistration.notification(raw.put("notification", "").toString(), "a"))
        assertNull(DeviceRegistration.notification("bad", "a"))
        assertNull(DeviceRegistration.notification("a".repeat(8200), "a"))
    }

    @Test fun pushScope() {
        val raw = json("v" to 1, "workspace" to "a", "kind" to "notification", "notification" to "n1")
        val data = mapOf("ow" to raw.toString())
        assertTrue(DeviceRegistration.accepts(data, "a"))
        assertFalse(DeviceRegistration.accepts(data, "b"))
        assertFalse(DeviceRegistration.accepts(mapOf("ow" to raw.put("v", 2).toString()), "a"))
    }
}
