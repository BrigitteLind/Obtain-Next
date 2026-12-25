package dev.bikram.obtainnext.data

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

// Check before constructing an HTTP header: header validation errors may echo the value.
internal fun normalizedGitHubToken(value: String?): String? {
    val token = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    require(token.length <= 1024 && Regex("[A-Za-z0-9._~+/-]+=*").matches(token))
    return token
}

/** Blocking operations. Keep the token out of settings, backups and UI state. */
class GitHubTokenStore(context: Context) {
    private val app = context.applicationContext
    private val file get() = AtomicFile(File(app.noBackupFilesDir, "github-token-v1"))

    fun hasToken(): Boolean = read() != null

    /** Missing, invalidated and unreadable credentials all fall back to anonymous requests. */
    fun read(): String? = synchronized(lock) {
        try {
            val blob = file.readFully()
            val key = keyStore().getKey(ALIAS, null) as? SecretKey ?: return@synchronized null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, IV_SIZE))
            val plain = cipher.doFinal(blob, IV_SIZE, blob.size - IV_SIZE)
            try {
                normalizedGitHubToken(plain.decodeToString())
            } finally {
                plain.fill(0)
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Blank input clears the credential. Never fall back to plaintext on a storage error. */
    fun save(token: String) {
        val value = normalizedGitHubToken(token)
        synchronized(lock) {
            try {
                val target = file
                if (value == null) {
                    target.delete()
                    check(!target.baseFile.exists())
                    keyStore().deleteEntry(ALIAS)
                    return
                }
                val key = keyStore().getKey(ALIAS, null) as? SecretKey ?: generateKey()
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key) // Keystore generates a new random IV per write.
                val iv = cipher.iv
                check(iv.size == IV_SIZE)
                val plain = value.encodeToByteArray()
                val encrypted = try {
                    cipher.doFinal(plain)
                } finally {
                    plain.fill(0)
                }
                val stream = target.startWrite()
                try {
                    stream.write(iv)
                    stream.write(encrypted)
                    target.finishWrite(stream)
                } catch (e: Exception) {
                    target.failWrite(stream)
                    throw e
                }
            } catch (_: Exception) {
                throw IllegalStateException("Could not update secure storage")
            }
        }
    }

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun generateKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
        init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }

    private companion object {
        val lock = Any()
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "obtainx.github-token.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
