package io.openworkspace.android.data

import io.openworkspace.android.auth.Origin
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*

class Failure(val status: Int, val code: String) : IOException(code)
class DecisionNeeded(val id: String) : IOException("A workspace decision is pending")
class AlreadyCompleted : IOException("The workspace already completed this change.")
class SessionLost : IOException("Sign in again")
class NotReady : IOException("The workspace is reachable but still starting. Try again shortly.")
class WrongServer : IOException("This address doesn't offer the required Open Workspace API.")
class InvalidReply : IOException("The workspace returned an unexpected response.")

fun json(vararg fields: Pair<String, Any?>) = JSONObject().also { obj -> fields.forEach { (k, v) -> if (v != null)obj.put(k, v) } }
fun JSONObject.text(name: String) = (opt(name) as? String)?.takeIf { it.isNotBlank() }
fun JSONObject.string(name: String) = text(name) ?: throw InvalidReply()
fun JSONArray.objects() = List(length()) { getJSONObject(it) }
fun JSONObject.rows(name: String) = getJSONArray(name).objects()
fun JSONObject.body() = toString().toRequestBody("application/json; charset=utf-8".toMediaType())
fun form(vararg params: Pair<String, String>) = FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()
fun httpClient() = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false)
    .followSslRedirects(false).connectTimeout(12, TimeUnit.SECONDS).readTimeout(35, TimeUnit.SECONDS)
    .pingInterval(30, TimeUnit.SECONDS)
    .writeTimeout(35, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS).build()

class Wire(val origin: Origin, val client: OkHttpClient) {
    @Volatile var lastId: String? = null
        private set
    fun request(path: String, token: String? = null) = Request.Builder().url(origin.endpoint(path))
        .header("x-request-id", UUID.randomUUID().toString()).header("Cache-Control", "no-store")
        .apply { if (token != null)header("Authorization", "Bearer $token") }
    fun <T> execute(request: Request, stream: Boolean = false, parse: (Response) -> T): T {
        if (!request.url.toString().startsWith(origin.url + "/")) throw WrongServer()
        val conn = if (stream)client.newBuilder().callTimeout(0, TimeUnit.SECONDS).build() else client
        return conn.newCall(request).execute().use { response ->
            lastId = response.header("x-request-id")?.takeIf { it == request.header("x-request-id") }
            if (!response.isSuccessful) {
                val error = try {
                    val obj = JSONObject(response.peekBody(8192).string())
                    val detail = obj.optJSONObject("detail")
                    if (response.code == 409 && request.method == "POST" && !request.header("Idempotency-Key").isNullOrBlank()
                        && obj.text("code") == "conflict" && detail?.opt("completed") == true && detail.opt("retained") == false
                    ) throw AlreadyCompleted()
                    val review = detail?.optJSONObject("request")
                    if (response.code == 403 && review?.text("state") == "waiting") {
                        review.text("id")?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{1,200}")) }?.let { throw DecisionNeeded(it) }
                    }
                    obj.text("code") ?: obj.text("error")
                } catch (_: JSONException) {
                    null
                }
                throw Failure(response.code, error?.takeIf { it.matches(Regex("[a-z_]{1,64}")) } ?: "http_error")
            }
            parse(response)
        }
    }
    fun read(builder: Request.Builder): Any = execute(builder.build()) { response ->
        val source = response.body?.source() ?: throw InvalidReply()
        if (source.request(6L * 1024 * 1024 + 1))throw Failure(0, "response_too_large")
        val content = source.readUtf8()
        if (content.trimStart().firstOrNull() !in listOf('{', '[')) throw InvalidReply()
        try {
            val decoder = JSONTokener(content)
            val parsed = decoder.nextValue()
            if ((parsed !is JSONObject && parsed !is JSONArray) || decoder.nextClean().code != 0) throw InvalidReply()
            parsed
        } catch (_: JSONException) {
            throw InvalidReply()
        }
    }
    fun post(path: String, payload: RequestBody) = read(request(path).post(payload)) as? JSONObject ?: throw InvalidReply()
    fun probe() {
        if ((read(request("/workspace-api/health/live")) as? JSONObject)?.opt("live") != true)throw WrongServer()
        try {
            if ((read(request("/workspace-api/health/ready")) as? JSONObject)?.opt("ready") != true)throw NotReady()
        } catch (e: Failure) {
            if (e.status == 503)throw NotReady() else throw e
        }
        val meta = read(request("/.well-known/oauth-authorization-server")) as? JSONObject ?: throw WrongServer()
        if (meta.text("issuer") != origin.url || meta.optJSONArray("code_challenge_methods_supported")
                ?.let { a -> (0 until a.length()).any { a.opt(it) == "S256" } } != true
        ) {
            throw WrongServer()
        }
        mapOf("authorization" to "authorize", "registration" to "register", "token" to "token", "revocation" to "revoke")
            .forEach { (k, v) -> if (meta.text("${k}_endpoint") != origin.url + "/workspace-api/oauth/$v")throw WrongServer() }
    }
}

fun supported(entries: JSONArray): Set<Op> {
    val known = Op.entries.associateBy { it.id }
    return entries.objects().mapNotNull { e ->
        val op = known[e.text("id")] ?: return@mapNotNull null
        val channels = e.optJSONArray("channels") ?: return@mapNotNull null
        op.takeIf {
            e.opt("version") == op.version && e.optJSONObject("availability")?.text("state") == "ready" &&
                (0 until channels.length()).any { channels.opt(it) == "http" }
        }
    }.toSet()
}
