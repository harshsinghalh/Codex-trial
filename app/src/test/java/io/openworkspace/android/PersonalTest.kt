package io.openworkspace.android

import io.openworkspace.android.auth.Store
import io.openworkspace.android.data.Area
import io.openworkspace.android.personal.*
import java.io.ByteArrayInputStream
import java.util.UUID
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class PersonalTest {
    private val uid = UUID.randomUUID().toString()
    private val origin = "https://" + "a".repeat(20) + ".supabase.co"
    private val key = "sb_publishable_" + "X".repeat(32)
    private val profile get() = JSONObject().put("format","openworkspace-personal-v1").put("url",origin).put("key",key)
    private val memory = mutableMapOf<String,JSONObject>()
    private val store = object : Store {
        override fun read(slot: String) = memory[slot]
        override fun write(slot: String, data: JSONObject?) {
            if (data == null) memory.remove(slot) else memory[slot] = JSONObject(data.toString())
        }
    }
    private val requests = mutableListOf<Request>()
    private fun api(handler: (Request) -> Pair<Int,String>): PersonalApi {
        val client = OkHttpClient.Builder().addInterceptor {
            val req = it.request()
            assertEquals(origin,"https://" + req.url.host)
            assertEquals(key, req.header("apikey"))
            requests += req
            val (code, body) = handler(req)
            Response.Builder().request(req).code(code).message("test").protocol(Protocol.HTTP_1_1)
                .body(body.toResponseBody()).build()
        }.build()
        return PersonalApi(Project(profile), store, client)
    }
    private fun auth(access: String = "current", id: String = uid, confirmed: Boolean = true) =
        JSONObject().put("access_token",access).put("refresh_token","rotated-$access").put("expires_in",3600)
            .put("user",JSONObject().put("id",id).put("email","owner@example.invalid").put("email_confirmed_at",if (confirmed) "now" else JSONObject.NULL)).toString()
    private fun ready() {
        store.write(SESSION,JSONObject().put("url",origin).put("token","current").put("id",uid)
            .put("refresh","previous").put("expires",System.currentTimeMillis()/1000+120))
    }
    private fun Request.data() = JSONObject(Buffer().also { body!!.writeTo(it) }.readUtf8())
    @Test fun profileOnlyAcceptsCleanProjectAndPublishableKey() {
        assertEquals(origin, Project(profile).url)
        for (host in listOf("$origin/", "$origin.evil.invalid", "$origin:444", "$origin?x=1",
            origin.replace("https","http"), origin.replace("//","//user@"), "$origin#login", "https://127.0.0.1")) {
            assertThrows(IllegalArgumentException::class.java) { Project(profile.put("url",host)) }
        }
        for (bad in listOf("sb_secret_" + "X".repeat(32), "eyJhbGci.invalid", "short", key+"\n")) {
            assertThrows(IllegalArgumentException::class.java) { Project(profile.put("key",bad)) }
        }
        assertThrows(IllegalArgumentException::class.java) { Project(profile.put("password","never")) }
    }
    @Test fun loginDoesNotPersistPasswordsAndLogoutIsLocalScope() {
        val subject = api { req -> when (req.url.encodedPath) {
            "/auth/v1/token" -> {
                assertNull(req.header("Authorization"))
                assertEquals("password",req.url.queryParameter("grant_type"))
                assertEquals("never-store-this",req.data().getString("password"))
                200 to auth()
            }
            "/auth/v1/logout" -> { assertEquals("local",req.url.queryParameter("scope")); 204 to "" }
            else -> { assertEquals("Bearer current",req.header("Authorization")); 200 to "[]" }
        } }
        subject.signIn("user@example.invalid","never-store-this")
        assertFalse(memory.toString().contains("never-store-this"))
        subject.entries()
        subject.signOut()
        assertFalse(memory.containsKey(SESSION))
        assertThrows(Problem::class.java) { subject.entries() }
        assertEquals(3,requests.size)
    }
    @Test fun codeSignInNeverCreatesAnAccount() {
        val subject = api { req ->
            assertNull(req.header("Authorization"))
            if (req.url.encodedPath == "/auth/v1/otp") {
                assertFalse(req.data().getBoolean("create_user"))
                200 to "{}"
            } else {
                assertEquals("/auth/v1/verify",req.url.encodedPath)
                assertEquals("email",req.data().getString("type"))
                assertEquals("098765",req.data().getString("token"))
                200 to auth()
            }
        }
        subject.requestCode("owner@example.invalid")
        assertTrue(memory.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { subject.verifyCode("owner@example.invalid","oops") }
        subject.verifyCode("owner@example.invalid","098765")
        assertFalse(memory.toString().contains("098765"))
        assertEquals(uid,memory[SESSION]!!.getString("id"))
        assertEquals(2,requests.size)
    }
    private val hash = "ab12".repeat(14)
    private fun link(kind: String) = origin + "/auth/v1/verify?token=" + hash + "&type=" + kind

    @Test fun emailLinksArePostedToTheProjectWithoutFollowingRedirects() {
        for (kind in listOf("invite", "signup", "magiclink", "email")) {
            val subject = api { req ->
                assertEquals("POST", req.method)
                assertEquals(origin + "/auth/v1/verify", req.url.toString())
                assertEquals(2, req.data().length())
                assertEquals(kind, req.data().getString("type"))
                assertEquals(hash, req.data().getString("token_hash"))
                200 to auth()
            }
            subject.verifyCode("Owner@example.invalid", link(kind) + "&redirect_to=http%3A%2F%2Flocalhost%3A3000")
            assertEquals(uid, memory[SESSION]!!.getString("id"))
            assertFalse(memory.toString().contains(hash))
        }
        assertEquals(4, requests.size)
    }
    @Test fun unrelatedMalformedAndWrappedLinksStayLocal() {
        val subject = api { error("No network request expected") }
        val good = link("signup")
        listOf(good.replace(origin, "https://example.invalid"), good.replace(origin, origin + ".invalid"),
            good.replace(origin, origin + "@example.invalid"), good.replace("/verify?", "/other?"),
            good + "#access_token=test", good + "&type=invite", good + "&token=" + hash,
            good.replace(hash, "bad"), good + "&extra=foo", link("recovery"), link("email_change"),
            good + "&redirect_to=" + "a".repeat(4096)).forEach {
            assertThrows(Problem::class.java) { subject.verifyCode("owner@example.invalid", it) }
        }
        assertTrue(requests.isEmpty())
        assertTrue(memory.isEmpty())
    }
    @Test fun mismatchedSignInEmailCannotOpenSession() {
        val subject = api { 200 to auth() }
        assertThrows(Problem::class.java) { subject.verifyCode("someone@example.invalid", link("invite")) }
        assertTrue(memory.isEmpty())
    }
    @Test fun expiredLinkDoesNotPersistOrEchoCredentials() {
        val subject = api { 403 to hash }
        val e = assertThrows(Problem::class.java) { subject.verifyCode("owner@example.invalid", link("signup")) }
        assertFalse(e.reason.contains(hash))
        assertTrue(memory.isEmpty())
    }
    @Test fun unconfirmedUserDenied() {
        val subject = api { 200 to auth(confirmed=false) }
        assertThrows(IllegalArgumentException::class.java) { subject.signIn("a@b","bad") }
        assertTrue(memory.isEmpty())
    }
    @Test fun sessionDoesNotCrossProjects() {
        ready()
        memory[SESSION]!!.put("url",origin + ".invalid")
        assertThrows(Problem::class.java) { api { error("no call expected") }.entries() }
        assertTrue(requests.isEmpty())
    }
    @Test fun singleRefreshOn401RotatesBeforeRetry() {
        ready()
        val subject = api { req -> when (requests.size) {
            1 -> 401 to "Expired"
            2 -> {
                assertEquals("refresh_token", req.url.queryParameter("grant_type"))
                assertEquals("previous",req.data().getString("refresh_token"))
                200 to auth("next")
            }
            else -> {
                assertEquals("rotated-next",memory[SESSION]!!.getString("refresh"))
                assertEquals("Bearer next",req.header("Authorization"))
                200 to "[]"
            }
        } }
        subject.entries()
        assertEquals(3,requests.size)
    }
    @Test fun invalidRefreshIsForgottenAndServerMessagesStayPrivate() {
        ready()
        memory[SESSION]!!.put("expires",1)
        val subject = api { 400 to "private details" }
        val e = assertThrows(Problem::class.java) { subject.entries() }
        assertFalse(e.reason.contains("details"))
        assertEquals(401,e.code)
        assertTrue(memory.isEmpty())
        assertEquals(1,requests.size)
    }
    @Test fun refreshCannotSwapAccounts() {
        ready()
        memory[SESSION]!!.put("expires",1)
        val subject = api { 200 to auth("other",UUID.randomUUID().toString()) }
        assertThrows(IllegalArgumentException::class.java) { subject.entries() }
        assertEquals("current",memory[SESSION]!!.getString("token"))
    }
    @Test fun staleWritesNeverOverwrite() {
        ready()
        val e = Entry(title="Trip",task=true,revision=9,due="2028-02-29")
        val subject = api { req ->
            assertEquals("eq."+e.id,req.url.queryParameter("id"))
            assertEquals("eq.9",req.url.queryParameter("revision"))
            assertEquals("return=representation",req.header("Prefer"))
            if (req.method == "PATCH") {
                assertFalse(req.data().has("owner_id"))
                assertFalse(req.data().has("revision"))
                assertFalse(req.data().has("kind"))
            } else assertEquals("DELETE",req.method)
            200 to "[]"
        }
        assertEquals(409,assertThrows(Problem::class.java) { subject.change(e) }.code)
        assertEquals(409,assertThrows(Problem::class.java) { subject.change(e,true) }.code)
        assertEquals(2,requests.size)
    }
    @Test fun noteValidationAndRoundTrip() {
        val note = Entry(title="Résumé",body="x".repeat(32000),starred=true)
        assertEquals(note.copy(revision=1),Entry.parse(note.json().put("revision",1)))
        assertFalse(note.copy(body=note.body+"a").valid)
        assertFalse(note.copy(done=true).valid)
        assertFalse(note.copy(task=true,due="2026-02-29").valid)
        assertTrue(note.copy(task=true,due="2028-02-29").valid)
        assertFalse(note.copy(title="  ").valid)
        assertFalse(note.copy(title="a".repeat(181)).valid)
    }
    @Test fun paginatedSearchCannotChangeRestParameters() {
        ready()
        val subject = api { req ->
            assertEquals("eq.false",req.url.queryParameter("done"))
            assertEquals("not.is.null",req.url.queryParameter("due_on"))
            assertNull(req.url.queryParameter("other"))
            assertEquals("80",req.url.queryParameter("offset"))
            assertEquals("41",req.url.queryParameter("limit"))
            assertEquals("eq.true",req.url.queryParameter("starred"))
            200 to "[]"
        }
        subject.entries(Area.Calendar,"&other=eq.5\"),foo(",2,false,true)
    }
    @Test fun privateFileLifecycleUsesAuthenticatedRoutes() {
        ready()
        var k = ""
        val subject = api { req ->
            val path = req.url.encodedPath
            assertEquals("Bearer current",req.header("Authorization"))
            when {
                req.method == "DELETE" -> {
                    assertEquals("$uid/$k",req.data().getJSONArray("prefixes").getString(0))
                    200 to "[{}]"
                }
                path.contains("/list/") -> {
                    assertEquals("$uid/",req.data().getString("prefix"))
                    200 to JSONArray().put(JSONObject().put("name",k).put("metadata",JSONObject().put("size",3))).toString()
                }
                req.method == "GET" -> {
                    assertEquals("/storage/v1/object/authenticated/personal-files/$uid/$k",path)
                    200 to "abc"
                }
                else -> {
                    assertTrue(path.startsWith("/storage/v1/object/personal-files/$uid/"))
                    k = path.substringAfterLast('/')
                    200 to "{}"
                }
            }
        }
        subject.upload("旅の予定.pdf","abc".toByteArray())
        val file = subject.files(0).single()
        assertEquals("旅の予定.pdf",file.name)
        assertArrayEquals("abc".toByteArray(),subject.read(file))
        subject.delete(file)
        assertEquals(4,requests.size)
    }
    @Test fun boundedFilesAndSafePaths() {
        assertThrows(Problem::class.java) { ByteArrayInputStream(ByteArray(4097)).bounded(4096) }
        assertEquals(4096,ByteArrayInputStream(ByteArray(4096)).bounded(4096).size)
        assertThrows(Problem::class.java) { CloudFile.create("z".repeat(256),0) }
        assertThrows(IllegalArgumentException::class.java) { CloudFile("../../file",1) }
        assertFalse(CloudFile.create("../x\u202etxt",1).name.contains('/'))
        assertFalse(CloudFile.create("../x\u202etxt",1).name.contains('\u202e'))
    }
    @Test fun stressRoundTripsAndFileKeys() {
        val keys = HashSet<String>()
        repeat(5000) { n ->
            val e = Entry(title="task $n",task=true,done=n%2==0,starred=n%3==0)
            assertEquals(e,Entry.parse(e.json().put("revision",0)))
            assertTrue(keys.add(CloudFile.create("Δ — 予定.md",n.toLong()).key))
        }
    }
}
