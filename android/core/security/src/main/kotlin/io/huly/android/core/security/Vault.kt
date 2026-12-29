// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

private const val STORE = "AndroidKeyStore"
private const val ALIAS = "huly.app.v1"
private const val BITS = 256
private const val SEED_LENGTH = 32
private val vaultLock = Any()

private fun newMaster(hardware: Boolean): SecretKey {
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
    val spec =
        KeyGenParameterSpec
            .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(BITS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && hardware) spec.setIsStrongBoxBacked(true)
    generator.init(spec.build())
    return generator.generateKey()
}

private fun master(context: Context): SecretKey =
    synchronized(vaultLock) {
        val keys = KeyStore.getInstance(STORE).apply { load(null) }
        val existing = keys.getKey(ALIAS, null) as? SecretKey
        when {
            existing != null -> existing
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE) -> {
                try {
                    newMaster(true)
                } catch (_: StrongBoxUnavailableException) {
                    newMaster(false)
                }
            }
            else -> newMaster(false)
        }
    }

// Call on the I/O dispatcher. Each preference and its name are authenticated together.
class Vault(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private val envelope = Envelope(master(context))

    fun read(name: String): String? =
        prefs.getString(name, null)?.let {
            val plain = envelope.decrypt(name, it)
            try {
                plain.decodeToString()
            } finally {
                plain.fill(0)
            }
        }

    fun update(vararg changes: Pair<String, String?>) =
        synchronized(vaultLock) {
            val edit = prefs.edit()
            for ((name, value) in changes) {
                if (value == null) {
                    edit.remove(name)
                } else {
                    val plain = value.toByteArray()
                    try {
                        edit.putString(name, envelope.encrypt(name, plain))
                    } finally {
                        plain.fill(0)
                    }
                }
            }
            check(edit.commit())
        }

    fun <T> withSeed(
        id: String,
        operation: (ByteArray) -> T,
    ): T {
        val name = "seed.$id"
        val bytes =
            synchronized(vaultLock) {
                prefs.getString(name, null)?.let { envelope.decrypt(name, it) } ?: ByteArray(SEED_LENGTH).also {
                    SecureRandom().nextBytes(it)
                    check(prefs.edit().putString(name, envelope.encrypt(name, it)).commit())
                }
            }
        return try {
            operation(bytes)
        } finally {
            bytes.fill(0)
        }
    }
}
