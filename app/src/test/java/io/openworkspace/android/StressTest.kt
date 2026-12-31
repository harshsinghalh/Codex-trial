package io.openworkspace.android

import io.openworkspace.android.auth.*
import io.openworkspace.android.data.*
import io.openworkspace.android.live.EventWindow
import io.openworkspace.android.transfer.Tus
import java.io.*
import java.net.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Deterministic faults exercise the actual HTTP client, response parser and auth logic. */
class StressTest {
    private val origin = Origin.parse("https://team.invalid")
    private fun wire(fn: (Request) -> Pair<Int, String>) =
        Wire(origin, httpClient().newBuilder().addInterceptor { chain ->
            val (status, body) = fn(chain.request())
            Response.Builder().protocol(Protocol.HTTP_1_1).request(chain.request()).code(status)
                .message("fixture").body(body.toResponseBody()).build()
        }.build())

    @Test fun onlyKeyedCompletionReceiptsAreRecognized() {
        for ((done, retained) in listOf(true to false, "true" to false, false to false, true to true, true to null)) {
            val w = wire { 409 to json("code" to "conflict", "detail" to json("completed" to done, "retained" to retained)).toString() }
            assertThrows(Failure::class.java) { w.read(w.request("/test").post(json().body())) }
            assertThrows(Failure::class.java) { w.read(w.request("/test").header("Idempotency-Key","id")) }
            val e = runCatching { w.read(w.request("/test").post(json().body()).header("Idempotency-Key","id")) }.exceptionOrNull()
            if (done == true && retained == false) assertTrue(e is AlreadyCompleted) else assertTrue(e is Failure)
        }
    }

    @Test fun statusMatrix() {
        for (status in listOf(400,401,403,404,409,413,422,429,500,502,503,504)) {
            val w = wire { status to json("error" to "refused", "details" to "redact-me").toString() }
            val error = assertThrows(Failure::class.java) { w.read(w.request("/test")) }
            assertEquals(status, error.status)
            assertFalse(message(error).contains("redact-me"))
            assertFalse(message(error).contains("Unexpected"))
        }
    }

    @Test fun largeAndMalformedResponses() {
        for (content in listOf("", "<html>", "42", "[]{}", "{", "{} trailing", "[1,2")) {
            val w = wire { 200 to content }
            assertThrows(InvalidReply::class.java) { w.read(w.request("/test")) }
        }
        val w = wire { 200 to "a".repeat(6*1024*1024+1) }
        assertEquals("response_too_large", assertThrows(Failure::class.java) { w.read(w.request("/test")) }.code)
    }

    @Test fun unavailableBeforeRequest() {
        for (ex in listOf(UnknownHostException(),ConnectException(),NoRouteToHostException(),SSLHandshakeException("test"))) {
            val saved = MemoryStore()
            val session = Session(wire { throw ex }, "client", saved, "run", Tokens("a","r",0))
            session.persist()
            assertThrows(ex.javaClass) { session.bearer() }
            assertTrue(session.active)
            assertEquals("r",saved.read("grant")!!.string("refresh"))
        }
    }

    @Test fun ambiguousRefreshErasesOnlyThisAccount() {
        for (ex in listOf(InterruptedIOException(),SocketTimeoutException(),EOFException(),Failure(401,"revoked"))) {
            val saved = MemoryStore()
            val s = Session(wire { throw ex }, "client", saved, "run", Tokens("a","r",0))
            s.persist()
            Drafts(saved).update("run","room",null,"local only")
            saved.write("cursor",json("key" to "run","id" to "event"))
            assertThrows(SessionLost::class.java) { s.bearer() }
            assertFalse(s.active)
            assertTrue(saved.data.isEmpty())
        }
    }

    @Test fun duplicateWritesNeverReplayOnTransportFaults() {
        for (status in listOf(400,403,404,409,413,422,429,500,502,503,504)) {
            val n = AtomicInteger()
            val w = wire { n.incrementAndGet(); status to "{}" }
            val s = Session(w,"client",MemoryStore(),"run",Tokens("access","r",Long.MAX_VALUE))
            assertThrows(Failure::class.java) {
                s.authenticated(false) { w.read(w.request("/test",it).post(json().body())) }
            }
            assertEquals(1,n.get())
        }
    }

    @Test fun thousandCallRefreshBurst() {
        val count = AtomicInteger()
        val w = wire {
            count.incrementAndGet()
            Thread.sleep(80)
            200 to json("refresh_token" to "r2","access_token" to "a2","expires_in" to 3600,
                "token_type" to "Bearer","scope" to "read write").toString()
        }
        val store = MemoryStore()
        val s = Session(w, "client",store,"run",Tokens("a1","r1",0))
        s.persist()
        val pool = Executors.newFixedThreadPool(24)
        try {
            val jobs = (1..1000).map { pool.submit(Callable { s.bearer("a1") }) }
            assertTrue(jobs.all { it.get(10,TimeUnit.SECONDS) == "a2" })
            assertEquals(1,count.get())
            assertEquals("r2",store.read("grant")!!.string("refresh"))
        } finally { pool.shutdownNow() }
    }

    @Test fun responseAfterConcurrentLogoutIsRejected() {
        val store = MemoryStore()
        val s = Session(wire { 200 to "{}" }, "client", store, "run", Tokens("a","r",Long.MAX_VALUE))
        s.persist()
        assertThrows(SessionLost::class.java) { s.authenticated(true) { s.clear(); "private response" } }
        assertTrue(store.data.isEmpty())
    }

    @Test fun replacementSessionWinsWhileRefreshIsInFlight() {
        val store = MemoryStore()
        val replacement = json("key" to "other","refresh" to "new-grant")
        val w = wire {
            store.write("grant", replacement)
            200 to json("refresh_token" to "r2","access_token" to "a2","expires_in" to 3600,
                "token_type" to "Bearer","scope" to "read").toString()
        }
        val s = Session(w,"client",store,"original",Tokens("a1","r1",0))
        s.persist()
        assertThrows(SessionLost::class.java) { s.bearer() }
        assertEquals("other",store.read("grant")!!.string("key"))
        assertFalse(s.active)
    }

    @Test fun recoverInterruptedRotation() {
        val store = MemoryStore()
        store.write("grant", json("key" to "interrupted", "rotating" to true))
        store.write("drafts", json("key" to "interrupted"))
        store.write("transfer", json("key" to "interrupted"))
        assertNull(Login(store,httpClient(),CALLBACK,true).restore())
        assertTrue(store.data.isEmpty())
    }

    @Test fun taskListAndUnicode() {
        val text = "x".repeat(199)+"📅"
        assertEquals(199,text.limitForInput(200).length)
        assertEquals(text,text.limitForInput(201))
        val rows = (0..9999).map { n ->
            json("id" to "id$n", "list" to "l", "state" to "open", "title" to "कृपया जाँचें 🌱 $n",
                "version" to 1, "access" to "read").asTask()
        }
        assertEquals(10000,rows.map { it.id }.distinct().size)
        assertTrue(rows.none { it.editable })
        assertThrows(InvalidReply::class.java) { json("state" to "open").asTask() }
        assertTrue(Change(Op.UpdateTask, "id", extra = "clearDue").payload().isNull("due"))
        assertFalse(Change(Op.UpdateTask, "id", extra = "star").payload().has("title"))
    }

    @Test fun eventBurstAndEviction() {
        val seen = EventWindow()
        for (i in 1..50000) {
            assertTrue(seen.accept("id$i"))
            assertFalse(seen.accept("id$i"))
        }
        assertTrue(seen.accept("id1"))
        assertFalse(seen.accept("id50000"))
    }

    @Test fun resumableOffsetBoundaries() {
        for (unit in listOf(1L,65536L,1048576L,4194304L,16777216L)) {
            val size = 2L*1024*1024*1024 + 3
            var offset = 0L
            while (offset < size) {
                val length = Tus.chunk(unit,offset,size)
                assertTrue(length in 1..16777216)
                offset += length
                assertTrue(offset == size || offset%unit == 0L)
            }
            assertEquals(size,offset)
            assertEquals(0,Tus.chunk(unit,offset,size))
        }
    }
}
