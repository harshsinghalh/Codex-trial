package io.openworkspace.android.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

class Vault(private val context: Context) : Store {
    private val keys by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }
    private val alias = "openworkspace.credentials.v1"
    private fun key(): SecretKey {
        val existing = keys.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build()
        )
        return generator.generateKey()
    }
    private fun record(slot: String) = AtomicFile(File(context.noBackupFilesDir, "ow-$slot"))

    @Synchronized override fun read(slot: String): JSONObject? {
        val file = record(slot)
        val data = try {
            file.readFully()
        } catch (e: java.io.FileNotFoundException) {
            if (file.baseFile.exists())throw e else return null
        }
        require(data.size in 29..262144)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        cipher.updateAAD(slot.toByteArray())
        return JSONObject(String(cipher.doFinal(data, 12, data.size - 12), Charsets.UTF_8))
    }

    @Synchronized override fun write(slot: String, data: JSONObject?) {
        val file = record(slot)
        if (data == null) {
            file.delete()
            check(!file.baseFile.exists())
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(slot.toByteArray())
        val encrypted = cipher.iv + cipher.doFinal(data.toString().toByteArray())
        val out = file.startWrite()
        try {
            out.write(encrypted)
            file.finishWrite(out)
        } catch (e: java.io.IOException) {
            file.failWrite(out)
            throw e
        }
    }
}
