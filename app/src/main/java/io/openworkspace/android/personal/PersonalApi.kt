package io.openworkspace.android.personal

import io.openworkspace.android.auth.Store
import io.openworkspace.android.data.Area
import java.io.*
import java.time.LocalDate
import java.util.Base64
import java.util.UUID
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*

const val PROFILE = "personal-profile"
const val SESSION = "personal-session"
const val MAX_FILE = 10 * 1024 * 1024
const val PAGE = 40
class Problem(val reason: String, val code: Int = 0) : IOException(reason)

class Project(json: JSONObject) {
    val url = json.getString("url")
    val key = json.getString("key")
    init {
        require(json.length() == 3 && json.getString("format") == "openworkspace-personal-v1")
        require(url.matches(Regex("https://[a-z0-9]{20}\\.supabase\\.co")))
        require(key.matches(Regex("sb_publishable_[a-zA-Z0-9_-]{24,160}")))
    }
}

data class Entry(
    val id: UUID = UUID.randomUUID(), val task: Boolean = false,
    val title: String = "", val body: String = "", val starred: Boolean = false,
    val done: Boolean = false, val due: String = "", val revision: Long = 0
) {
    val dateValid get() = due.isEmpty() || (due.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) &&
        runCatching { LocalDate.parse(due).year > 0 }.getOrDefault(false))
    val valid get() = title.isNotBlank() && title.length <= 180 && body.length <= 32000 &&
        (task || (!done && due.isEmpty())) && dateValid
    fun json(): JSONObject {
        require(valid)
        return JSONObject().apply {
            if (revision == 0L) {
                put("id", id.toString())
                put("kind", if (task) "task" else "note")
            }
            put("title", title.trim())
            put("body", body)
            put("starred", starred)
            put("done", done)
            put("due_on", if (due.isEmpty()) JSONObject.NULL else due)
        }
    }
    companion object {
        fun parse(o: JSONObject) = Entry(UUID.fromString(o.getString("id")), o.getString("kind") == "task",
            o.getString("title"), o.getString("body"), o.getBoolean("starred"), o.getBoolean("done"),
            if (o.isNull("due_on")) "" else o.getString("due_on"), o.getLong("revision"))
    }
}

fun InputStream.bounded(limit: Int): ByteArray = use { input ->
    val buf = ByteArray(16384)
    val out = ByteArrayOutputStream()
    while (true) {
        val size = input.read(buf)
        if (size < 0) break
        if (size == 0 || out.size() + size > limit) throw Problem("This file is too large.")
        out.write(buf, 0, size)
    }
    out.toByteArray()
}

private fun safeName(s: String) = s.replace(Regex("[\\p{Cc}\\p{Cf}/\\\\]"), "_").trim().trim('.').ifEmpty { "Document" }
data class CloudFile(val key: String, val bytes: Long) {
    init { require(key.matches(Regex("[0-9a-f-]{36}--[A-Za-z0-9_-]{1,360}"))) }
    val name = safeName(String(Base64.getUrlDecoder().decode(key.drop(38)), Charsets.UTF_8))
    companion object {
        fun create(name: String, bytes: Long): CloudFile {
            val value = safeName(name).toByteArray()
            if (value.size > 255) throw Problem("Shorten the filename and try again.")
            val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(value)
            return CloudFile(UUID.randomUUID().toString() + "--" + encoded, bytes)
        }
    }
}

/** PersonalModel serializes all calls, including refresh and sign-out. */
class PersonalApi(private val project: Project, private val store: Store, http: OkHttpClient) {
    private val client = http.newBuilder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).build()
    private val base = project.url.toHttpUrl()
    private val items = "rest/v1/personal_items"
    private val files = "storage/v1/object/personal-files"
    private fun json(o: JSONObject) = o.toString().toRequestBody("application/json".toMediaType())
    private fun call(
        path: String, token: String?, method: String = "GET", body: RequestBody? = null,
        params: Map<String, String> = emptyMap(), limit: Int = MAX_FILE
    ): ByteArray {
        val url = base.newBuilder().addPathSegments(path).apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val req = Request.Builder().url(url).method(method, body).header("apikey", project.key)
            .header("Cache-Control", "no-store").apply {
                if (token != null) header("Authorization", "Bearer $token")
                if (path == items && method != "GET") header("Prefer", "return=representation")
            }.build()
        return client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                val message = when {
                    res.code == 429 -> "Too many attempts. Please wait a few minutes."
                    res.code >= 500 -> "The service is unavailable. Try again later."
                    path == "auth/v1/verify" -> "That code or link is invalid or expired. Request a fresh email and copy the link without opening it."
                    path == "auth/v1/otp" -> "Couldn’t send a code. Check your email settings in Supabase."
                    path == "auth/v1/token" -> "Sign-in failed. Check your project, email and password."
                    res.code == 401 -> "Please sign in again."
                    res.code == 403 -> "Your account does not have access."
                    res.code == 409 -> "That change may already be saved. Refresh to check."
                    res.code == 413 -> "Choose a file up to 10 MiB."
                    else -> "The project could not complete this request."
                }
                throw Problem(message, res.code)
            }
            res.body?.byteStream()?.bounded(limit) ?: byteArrayOf()
        }
    }
    private fun authorize(grant: String, data: JSONObject, previous: String? = null): JSONObject {
        val bytes = call("auth/v1/token", null, "POST", json(data), mapOf("grant_type" to grant), 65536)
        return accept(bytes, previous)
    }
    fun requestCode(email: String) {
        val data = JSONObject().put("email", email.trim()).put("create_user", false)
        call("auth/v1/otp", null, "POST", json(data), limit = 65536)
    }
    // A pasted link is data. Never visit it, follow its redirect or send it to another host.
    private fun emailLink(raw: String): JSONObject {
        val badLink = "Copy the original sign-in link for this project. Check the address and try again."
        if (raw.length > 4096 || !raw.startsWith(project.url + "/auth/v1/verify?") ||
            raw.any { it.isWhitespace() || it.isISOControl() }) throw Problem(badLink)
        val link = raw.toHttpUrlOrNull() ?: throw Problem(badLink)
        if (link.fragment != null || link.querySize != link.queryParameterNames.size ||
            link.queryParameterNames.any { it !in setOf("token", "type", "redirect_to") }) throw Problem(badLink)
        val token = link.queryParameter("token") ?: throw Problem(badLink)
        val kind = link.queryParameter("type") ?: throw Problem(badLink)
        if (!token.matches(Regex("[a-zA-Z0-9_-]{32,256}")) ||
            kind !in setOf("magiclink", "signup", "invite", "email")) throw Problem(badLink)
        return JSONObject().put("token_hash", token).put("type", kind)
    }
    fun verifyCode(email: String, code: String) {
        val input = code.trim()
        val data = if (input.startsWith("https://")) emailLink(input) else {
            require(input.matches(Regex("[0-9]{6,10}")))
            JSONObject().put("email", email.trim()).put("token", input).put("type", "email")
        }
        accept(call("auth/v1/verify", null, "POST", json(data), limit = 65536), null, email.trim())
    }
    private fun accept(bytes: ByteArray, previous: String?, expectedEmail: String? = null): JSONObject {
        val reply = JSONObject(String(bytes, Charsets.UTF_8))
        val user = reply.getJSONObject("user")
        require(!user.isNull("email_confirmed_at") && !user.optBoolean("is_anonymous"))
        if (expectedEmail != null && !user.optString("email").equals(expectedEmail, ignoreCase = true)) {
            throw Problem("The sign-in email belongs to a different account. Request a new email for this address.")
        }
        val uid = UUID.fromString(user.getString("id")).toString()
        require(previous == null || previous == uid)
        return JSONObject().apply {
            put("url", project.url)
            put("id", uid)
            put("token", reply.getString("access_token").also { require(it.isNotBlank()) })
            put("refresh", reply.getString("refresh_token").also { require(it.isNotBlank()) })
            put("expires", System.currentTimeMillis() / 1000 + reply.getLong("expires_in").coerceIn(1L, 86400L))
        }.also { store.write(SESSION, it) }
    }
    fun signIn(email: String, password: String) {
        authorize("password", JSONObject().put("email", email.trim()).put("password", password))
    }
    private fun refresh(old: JSONObject): JSONObject = try {
        authorize("refresh_token", JSONObject().put("refresh_token", old.getString("refresh")), old.getString("id"))
    } catch (e: Problem) {
        if (e.code !in listOf(400, 401, 403)) throw e
        store.write(SESSION, null)
        throw Problem("Your session has ended. Sign in again.", 401)
    }
    private fun <T> authenticated(run: (String, String) -> T): T {
        val current = store.read(SESSION)
        if (current == null || current.optString("url") != project.url) throw Problem("Please sign in again.", 401)
        val session = if (current.getLong("expires") <= System.currentTimeMillis() / 1000 + 60) refresh(current) else current
        fun send(s: JSONObject) = run(s.getString("token"), s.getString("id"))
        return try {
            send(session)
        } catch (e: Problem) {
            if (e.code != 401 || current !== session) throw e
            send(refresh(session))
        }
    }
    fun signOut() {
        try {
            authenticated { t, _ -> call("auth/v1/logout", t, "POST", json(JSONObject()), mapOf("scope" to "local")) }
        } finally {
            store.write(SESSION, null)
        }
    }
    fun entries(area: Area = Area.Home, query: String = "", page: Int = 0, notes: Boolean = false, stars: Boolean = false) =
        authenticated { token, _ ->
            require(page >= 0)
            val p = mutableMapOf("order" to "starred.desc,updated_at.desc,id", "limit" to (PAGE + 1).toString(),
                "offset" to (page * PAGE).toString())
            if (area == Area.Tasks || area == Area.Calendar) p["kind"] = "eq.task"
            else if (notes) p["kind"] = "eq.note"
            if (area == Area.Calendar) {
                p["due_on"] = "not.is.null"
                p["done"] = "eq.false"
                p["order"] = "due_on.asc,updated_at.desc,id"
            }
            if (stars) p["starred"] = "eq.true"
            val term = query.trim().take(90)
            if (term.isNotEmpty()) {
                val escaped = term.replace("\\", "\\\\").replace("\"", "\\\"")
                p["or"] = "(title.ilike.\"*$escaped*\",body.ilike.\"*$escaped*\")"
            }
            val rows = JSONArray(String(call(items, token, params = p), Charsets.UTF_8))
            List(rows.length()) { Entry.parse(rows.getJSONObject(it)) }
        }
    fun change(entry: Entry, remove: Boolean = false): Entry = authenticated { token, _ ->
        val fresh = entry.revision == 0L
        require(!remove || !fresh)
        val filters = if (fresh) emptyMap() else mapOf("id" to "eq." + entry.id, "revision" to "eq." + entry.revision)
        val method = if (remove) "DELETE" else if (fresh) "POST" else "PATCH"
        val result = JSONArray(String(call(items, token, method, if (remove) null else json(entry.json()), filters), Charsets.UTF_8))
        if (result.length() != 1) throw Problem("This item changed elsewhere. Copy any edits, then reopen it.", 409)
        Entry.parse(result.getJSONObject(0)).also { require(entry.id == it.id) }
    }
    fun files(page: Int): List<CloudFile> = authenticated { token, uid ->
        val params = JSONObject().put("prefix", "$uid/").put("limit", PAGE + 1).put("offset", page * PAGE)
            .put("sortBy", JSONObject().put("column", "created_at").put("order", "desc"))
        val result = JSONArray(String(call("storage/v1/object/list/personal-files", token, "POST", json(params)), Charsets.UTF_8))
        List(result.length()) {
            val o = result.getJSONObject(it)
            CloudFile(o.getString("name"), o.getJSONObject("metadata").getLong("size"))
        }
    }
    fun upload(name: String, bytes: ByteArray) {
        if (bytes.size > MAX_FILE) throw Problem("Choose a file up to 10 MiB.")
        val file = CloudFile.create(name, bytes.size.toLong())
        authenticated { token, uid ->
            call("$files/$uid/" + file.key, token, "POST", bytes.toRequestBody("application/octet-stream".toMediaType()))
        }
    }
    fun read(file: CloudFile) = authenticated { token, uid ->
        call("storage/v1/object/authenticated/personal-files/$uid/" + file.key, token)
    }
    fun delete(file: CloudFile) {
        authenticated { token, uid ->
            val params = JSONObject().put("prefixes", JSONArray().put("$uid/" + file.key))
            val result = JSONArray(String(call(files, token, "DELETE", json(params)), Charsets.UTF_8))
            if (result.length() != 1) throw Problem("File was not deleted. Refresh and check access.")
        }
    }
}
