// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.security

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val IV_LENGTH = 12
private const val TAG_BITS = 128
private const val SCHEME = "AES/GCM/NoPadding"

fun scope(vararg components: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    components.forEach {
        val bytes = it.toByteArray()
        digest.update(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(bytes.size).array())
        digest.update(bytes)
    }
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest())
}

internal class Envelope(
    private val secret: SecretKey,
) {
    fun encrypt(
        name: String,
        input: ByteArray,
    ): String {
        val cipher = Cipher.getInstance(SCHEME)
        cipher.init(Cipher.ENCRYPT_MODE, secret)
        check(cipher.iv.size == IV_LENGTH)
        cipher.updateAAD(name.toByteArray())
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(input))
    }

    fun decrypt(
        name: String,
        encoded: String,
    ): ByteArray {
        val data = Base64.getDecoder().decode(encoded)
        val cipher = Cipher.getInstance(SCHEME)
        cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, data, 0, IV_LENGTH))
        cipher.updateAAD(name.toByteArray())
        return cipher.doFinal(data, IV_LENGTH, data.size - IV_LENGTH)
    }
}
