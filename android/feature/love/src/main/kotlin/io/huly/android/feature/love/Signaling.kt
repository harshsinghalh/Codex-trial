// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import io.huly.android.core.enginebridge.Discovery
import okhttp3.CertificatePinner
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import java.io.IOException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/** An SDK reconnect, validation request or region lookup must stay on this workspace's media origin. */
internal fun HttpUrl.matchesOrigin(other: HttpUrl) =
    isHttps && other.isHttps && host == other.host && port == other.port &&
        other.username.isEmpty() && other.password.isEmpty()

internal fun Discovery.signalingClient(socket: String): OkHttpClient {
    require(socket.startsWith("wss://"))
    val origin = socket.replaceFirst("wss:", "https:").toHttpUrl()
    require(origin.matchesOrigin(origin) && origin.query == null && origin.fragment == null)
    val client =
        OkHttpClient
            .Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                if (!origin.matchesOrigin(chain.request().url)) throw IOException("Unexpected signaling origin")
                chain.proceed(chain.request())
            }
    pem?.let { roots ->
        val chain = CertificateFactory.getInstance("X.509").generateCertificates(roots.byteInputStream())
        require(chain.isNotEmpty())
        val trust = HandshakeCertificates.Builder().addPlatformTrustedCertificates()
        chain.forEach { trust.addTrustedCertificate(it as X509Certificate) }
        val certificates = trust.build()
        client.sslSocketFactory(certificates.sslSocketFactory(), certificates.trustManager)
    }
    pin?.let { value ->
        val expected = "sha256/" + value.removePrefix("sha256/")
        val verifier = client.build().hostnameVerifier
        client.hostnameVerifier { name, session ->
            verifier.verify(name, session) && CertificatePinner.pin(session.peerCertificates.first()) == expected
        }
    }
    return client.build()
}
