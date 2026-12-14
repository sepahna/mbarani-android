package com.v2ray.ang.handler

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

internal interface RefreshVault {
    fun read(): String?
    fun write(value: String?)
}

internal class TokenCipher(private val key: SecretKey) {
    fun seal(value: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        require(cipher.iv.size == 12)
        return cipher.iv + cipher.doFinal(value.toByteArray())
    }

    fun open(bytes: ByteArray): String {
        require(bytes.size in 29..4096)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }
}

/** Local fixture only. A future remote origin must use a separate key and storage namespace. */
internal class BridgeVault(private val context: Context, private val site: Boolean = false) : RefreshVault {
    private val file by lazy { AtomicFile(File(context.noBackupFilesDir, if (site) "site-session-6" else "bridge-local-v1")) }
    private val alias = if (site) "barani.site.session.6" else "barani.alpha3.local.v1"

    private fun cipher(): TokenCipher {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return TokenCipher(existing)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return TokenCipher(generator.generateKey())
    }

    override fun read(): String? {
        if (!file.baseFile.exists()) return null
        return try {
            cipher().open(file.readFully())
        } catch (_: Exception) {
            write(null)
            null
        }
    }

    override fun write(value: String?) {
        if (value == null) {
            file.delete()
            check(!file.baseFile.exists())
            return
        }
        val sealed = cipher().seal(value)
        val stream = file.startWrite()
        try {
            stream.write(sealed)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }
}
