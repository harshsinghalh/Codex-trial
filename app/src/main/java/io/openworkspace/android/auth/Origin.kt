package io.openworkspace.android.auth

import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

fun fileFromLink(raw: String, origin: String): String? {
    if (!origin.startsWith("https://") || !raw.startsWith("$origin/d/"))return null
    return raw.removePrefix("$origin/d/").takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,256}")) }
}

class BadAddress : IllegalArgumentException("Enter an HTTPS workspace address without a path, user name or password.")
class InvalidReturn : IllegalArgumentException("This sign-in link is invalid or has expired. Start again.")
class ConsentDenied : IllegalArgumentException("Sign-in was cancelled. You can try again when you're ready.")

@JvmInline
value class Origin private constructor(val url: String) {
    companion object {
        fun parse(raw: String, localDebug: Boolean = false): Origin {
            val s = raw.trim(' ')
            if (s.isEmpty() || s.length > 512 || s.any { it.isWhitespace() || it.isISOControl() || it in "\\@%?#" }) throw BadAddress()
            val uri = try {
                URI(s)
            } catch (_: java.net.URISyntaxException) {
                throw BadAddress()
            }
            val u = s.toHttpUrlOrNull() ?: throw BadAddress()
            val host = uri.host ?: throw BadAddress()
            val local = localDebug && u.scheme == "http" && host == "127.0.0.1" && u.port >= 1024
            if (!(u.isHttps || local) || uri.rawPath !in listOf("", "/") || uri.rawAuthority.endsWith(":") ||
                host.endsWith(".") || uri.port == 0 || (uri.port != -1 && u.port != uri.port)
            ) {
                throw BadAddress()
            }
            if (host.all { it.isDigit() || it == '.' } && (
                    host.split('.').size != 4 || host.split('.').any {
                        it.toIntOrNull() !in 0..255 || it.toIntOrNull().toString() != it
                    }
                    )
            ) {
                throw BadAddress()
            }
            return Origin(u.toString().removeSuffix("/"))
        }
    }
    fun endpoint(path: String): HttpUrl {
        require(path.startsWith("/") && !path.startsWith("//") && '\\' !in path && '#' !in path)
        return requireNotNull((url + path).toHttpUrlOrNull()).also {
            require(it.toString().startsWith("$url/") && it.encodedPath == path.substringBefore('?'))
        }
    }
}

object Proof {
    private val random = SecureRandom()
    private fun encode(data: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(data)
    fun nonce() = encode(ByteArray(32).also(random::nextBytes))
    fun challenge(verifier: String) = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
}

class Attempt(
    val origin: Origin,
    val client: String,
    val redirect: String,
    val state: String = Proof.nonce(),
    val verifier: String = Proof.nonce(),
    val started: Long = System.currentTimeMillis()
) {
    fun authorization() = origin.endpoint("/workspace-api/oauth/authorize").newBuilder()
        .addQueryParameter("response_type", "code").addQueryParameter("client_id", client)
        .addQueryParameter("redirect_uri", redirect).addQueryParameter("scope", "read write")
        .addQueryParameter("state", state).addQueryParameter("code_challenge", Proof.challenge(verifier))
        .addQueryParameter("code_challenge_method", "S256").build()

    fun verify(raw: String, now: Long = System.currentTimeMillis()): String {
        if (!raw.startsWith("$redirect?") || '#' in raw || raw.length > 8192 || now - started !in 0L..600000L) throw InvalidReturn()
        fun decode(s: String) = try {
            URLDecoder.decode(s, "UTF-8")
        } catch (_: IllegalArgumentException) {
            throw InvalidReturn()
        }
        val args = mutableMapOf<String, String>()
        for (pair in raw.substringAfter('?').split('&')) {
            if ('=' !in pair) throw InvalidReturn()
            val key = decode(pair.substringBefore('='))
            val value = decode(pair.substringAfter('='))
            if (key.isBlank() || value.any { it.isISOControl() } || args.put(key, value) != null) throw InvalidReturn()
        }
        if (args["iss"] != origin.url || !MessageDigest.isEqual(state.toByteArray(), args["state"]?.toByteArray()) ||
            ("code" in args && "error" in args)
        ) {
            throw InvalidReturn()
        }
        if ("error" in args) throw ConsentDenied()
        return args["code"]?.takeIf { it.isNotBlank() } ?: throw InvalidReturn()
    }
}
