// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import io.huly.android.core.security.scope
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64

@androidx.compose.runtime.Immutable
data class Profile(
    val front: String,
    val account: String,
    val label: String,
    val accounts: String,
) {
    val id: String get() = scope(front, account)
}

@androidx.compose.runtime.Immutable
data class Space(
    val id: String,
    val slug: String,
    val title: String,
    val mode: String,
)

@androidx.compose.runtime.Immutable
data class Site(
    val front: String,
    val accounts: String,
    val version: String,
    val certificate: String,
) {
    val supported: Boolean get() = version.isBlank() || version.removePrefix("v").startsWith("0.7.")
}

internal fun JSONObject.required(key: String): String =
    (get(key) as? String)?.takeIf(String::isNotBlank) ?: throw IllegalArgumentException("Missing $key")

internal fun profiles(text: String?): PersistentList<Profile> {
    val values = JSONArray(text ?: "[]")
    return (0 until values.length())
        .map {
            val item = values.getJSONObject(it)
            Profile(item.required("front"), item.required("account"), item.required("label"), item.required("accounts"))
        }.toPersistentList()
}

internal fun PersistentList<Profile>.encoded(): String =
    JSONArray()
        .apply {
            for (item in this@encoded) {
                put(
                    JSONObject()
                        .put("front", item.front)
                        .put("account", item.account)
                        .put("label", item.label)
                        .put("accounts", item.accounts),
                )
            }
        }.toString()

fun spaces(text: String): PersistentList<Space> {
    val values = JSONArray(text)
    return (0 until values.length())
        .map {
            val item = values.getJSONObject(it)
            Space(item.required("uuid"), item.required("url"), item.required("name"), item.optString("mode"))
        }.distinctBy { it.id }
        .toPersistentList()
}

internal fun describeCertificate(bytes: ByteArray): String {
    val cert =
        CertificateFactory
            .getInstance("X.509")
            .generateCertificate(bytes.inputStream()) as X509Certificate
    val digest = MessageDigest.getInstance("SHA-256").digest(cert.publicKey.encoded)
    val pin = Base64.getEncoder().encodeToString(digest)
    return listOf(
        cert.subjectX500Principal.name,
        "Issued by ${cert.issuerX500Principal.name}",
        "Valid from ${cert.notBefore}",
        "Expires ${cert.notAfter}",
        "sha256/$pin",
    ).joinToString("\n")
}
