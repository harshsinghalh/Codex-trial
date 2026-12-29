// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator

class EnvelopeTest {
    private val envelope = Envelope(KeyGenerator.getInstance("AES").generateKey())
    private val secret = "workspace credential".toByteArray()

    @Test
    fun randomNonceAndRoundtrip() {
        val a = envelope.encrypt("a", secret)
        assertNotEquals(a, envelope.encrypt("a", secret))
        assertArrayEquals(secret, envelope.decrypt("a", a))
    }

    @Test
    fun rejectsSwappedOrChangedValues() {
        val a = envelope.encrypt("a", secret)
        assertThrows(AEADBadTagException::class.java) { envelope.decrypt("b", a) }
        val bytes = Base64.getDecoder().decode(a)
        bytes[0] = bytes[0].inc()
        assertThrows(
            AEADBadTagException::class.java,
        ) { envelope.decrypt("a", Base64.getEncoder().encodeToString(bytes)) }
    }

    @Test
    fun isolatedWorkspacePaths() {
        assertNotEquals(scope("a", "bc"), scope("ab", "c"))
        assertNotEquals(scope("a", "b", "c"), scope("d", "b", "c"))
    }
}
