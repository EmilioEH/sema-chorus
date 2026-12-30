package com.emilioeh.semachorus.work

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores the user's GitHub token outside prompts, logs, and plain SharedPreferences. */
interface TokenStore {
    fun get(): String?
    fun set(token: String?)
    fun hasToken(): Boolean = !get().isNullOrBlank()
}

class MemoryTokenStore(private var value: String? = null) : TokenStore {
    override fun get(): String? = value?.takeIf { it.isNotBlank() }
    override fun set(token: String?) { value = token?.trim()?.takeIf { it.isNotEmpty() } }
}

/** Encrypts the GitHub Fine-Grained PAT with an AES-256-GCM key held in Android Keystore. */
class KeystoreTokenStore(context: Context) : TokenStore {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun get(): String? {
        val raw = prefs.getString(KEY_DATA, null) ?: return null
        return runCatching {
            val blob = Base64.decode(raw, Base64.NO_WRAP)
            if (blob.size <= IV_BYTES) return null
            val iv = blob.copyOfRange(0, IV_BYTES)
            val cipherText = blob.copyOfRange(IV_BYTES, blob.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8).takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    override fun set(token: String?) {
        val clean = token?.trim().orEmpty()
        if (clean.isEmpty()) {
            prefs.edit().remove(KEY_DATA).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
        val combined = cipher.iv + encrypted
        prefs.edit().putString(KEY_DATA, Base64.encodeToString(combined, Base64.NO_WRAP)).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(ALIAS, null)
        if (existing is SecretKey) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "sema_github_pat"
        const val PREFS = "sema_vault"
        const val KEY_DATA = "gh_token_enc"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

/** Strips GitHub tokens and token-like patterns from errors, logs, and messages. */
object SecretScrubber {
    private val tokenPattern = Regex("""\b(?:ghp|gho|ghu|ghs)_[A-Za-z0-9_]{20,}|\bgithub_pat_[A-Za-z0-9_]{20,}""")

    fun scrub(text: String, knownToken: String? = null): String {
        var out = text
        val t = knownToken?.trim().orEmpty()
        if (t.length >= 6) out = out.replace(t, "[redacted]")
        return tokenPattern.replace(out, "[redacted]")
    }
}
