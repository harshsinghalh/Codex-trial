// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class PrivateServerTest {
    private val pin = "sha256/" + Base64.getEncoder().encodeToString(ByteArray(32))
    private val server = "https://team.invalid/"

    private fun certificate(): X509Certificate {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as java.security.KeyStore?)
        return factory.trustManagers.filterIsInstance<X509TrustManager>().first().acceptedIssuers.first {
            it.basicConstraints >= 0 && it.subjectX500Principal == it.issuerX500Principal &&
                runCatching {
                    it.checkValidity()
                    it.verify(it.publicKey)
                }.isSuccess
        }
    }

    private fun data(
        front: String = server,
        hash: String = pin,
        root: String = Base64.getEncoder().encodeToString(certificate().encoded),
    ) = "Huly-Android-1\n$front\n$hash\n$root\n"

    @Test fun acceptsOneLocalTrustProfile() {
        val file = readPrivateServer(data().byteInputStream())
        assertEquals(server, file.address)
        assertEquals(pin, file.pin)
        assertTrue(file.pem.startsWith("-----BEGIN CERTIFICATE-----"))
        assertTrue(file.pem.endsWith("-----END CERTIFICATE-----"))
    }

    @Test fun rejectsSecretsOverridesAndInvalidTrust() {
        val rows =
            listOf(
                data(front = "http://team.invalid/"),
                data(front = "https://a:b@team.invalid/"),
                data(front = server + "?token=x"),
                data(front = server + "../"),
                data(hash = "sha256/bad"),
                data(root = "bm90LWEtY2VydA=="),
                data() + "account=example",
                "Z".repeat(16385),
            )
        rows.forEach { raw ->
            assertThrows(Exception::class.java) { readPrivateServer(raw.byteInputStream()) }
        }
    }
}
