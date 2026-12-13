package com.ramesh.gemmarouter.models

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Tiny key-value store, so the logic below can be tested without Android. */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

/** [KeyValueStore] backed by private SharedPreferences. */
class PrefsStore(private val prefs: SharedPreferences) : KeyValueStore {
    constructor(context: Context, name: String) : this(context.getSharedPreferences(name, Context.MODE_PRIVATE))

    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}

/** Encrypts and decrypts short secrets. */
interface SecretCipher {
    fun encrypt(plain: String): String
    fun decrypt(encrypted: String): String
}

/** AES-GCM with a key kept in the Android Keystore; the key never leaves secure storage. */
class KeystoreCipher(private val alias: String = "gemma_router_hf_token") : SecretCipher {
    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(data, Base64.NO_WRAP)
    }

    override fun decrypt(encrypted: String): String {
        val data = Base64.decode(encrypted, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        }
        return String(cipher.doFinal(data.copyOfRange(12, data.size)), Charsets.UTF_8)
    }
}

/**
 * The user's own Hugging Face access token, needed for gated models such as Gemma.
 * Stored encrypted on the device; never bundled with the app or sent anywhere but Hugging Face.
 */
class HuggingFaceTokens(private val store: KeyValueStore, private val cipher: SecretCipher) {

    fun get(): String? = store.get(KEY)?.let { runCatching { cipher.decrypt(it) }.getOrNull() }

    fun hasToken(): Boolean = get() != null

    /** Saves [token] after trimming. @throws IllegalArgumentException if it doesn't look like a token. */
    fun save(token: String) {
        val trimmed = token.trim()
        require(isPlausible(trimmed)) { "That doesn't look like a Hugging Face token (it starts with hf_)." }
        store.put(KEY, cipher.encrypt(trimmed))
    }

    fun clear() = store.put(KEY, null)

    companion object {
        private const val KEY = "hf_token"

        /** Hugging Face user tokens start with "hf_" and are long, with no spaces. */
        fun isPlausible(token: String): Boolean = token.startsWith("hf_") && token.length >= 20 && token.none { it.isWhitespace() }

        fun forDevice(context: Context) =
            HuggingFaceTokens(PrefsStore(context.applicationContext, "gemma_router_secrets"), KeystoreCipher())
    }
}

/** Records that the user accepted a model's licence in this app, and which version of the terms. */
class LicenseAcceptance(private val store: KeyValueStore, private val nowMs: () -> Long = System::currentTimeMillis) {

    /** True if [spec] needs no acceptance, or the user accepted its current terms. */
    fun isAccepted(spec: ModelSpec): Boolean =
        !spec.requiresLicenseAcceptance || store.get(key(spec))?.substringBefore('|') == spec.licenseUrl

    fun accept(spec: ModelSpec) = store.put(key(spec), "${spec.licenseUrl}|${nowMs()}")

    fun revoke(spec: ModelSpec) = store.put(key(spec), null)

    private fun key(spec: ModelSpec) = "license_${spec.id}"

    companion object {
        fun forDevice(context: Context) = LicenseAcceptance(PrefsStore(context.applicationContext, "gemma_router_licenses"))
    }
}
