package com.chatsoul.her.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android KeyStore AES-256-GCM storage for sensitive credentials
 * (LLM API Key, OneBot access token, Telegram bot token) plus lightweight app prefs.
 */
class SecretStore(context: Context) {

    private val appContext = context.applicationContext
    private val secretPrefs = appContext.getSharedPreferences(SECRET_PREFS, Context.MODE_PRIVATE)
    private val appPrefs = appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)

    var apiKey: String
        get() = decrypt(KEY_API_KEY)
        set(value) = encrypt(KEY_API_KEY, value.trim())

    var qqToken: String
        get() = decrypt(KEY_QQ_TOKEN)
        set(value) = encrypt(KEY_QQ_TOKEN, value.trim())

    var botToken: String
        get() = decrypt(KEY_BOT_TOKEN)
        set(value) = encrypt(KEY_BOT_TOKEN, value.trim())

    var lastMode: String
        get() = appPrefs.getString(PREF_LAST_MODE, "qq") ?: "qq"
        set(value) = appPrefs.edit().putString(PREF_LAST_MODE, value).apply()

    var wasRunning: Boolean
        get() = appPrefs.getBoolean(PREF_WAS_RUNNING, false)
        set(value) = appPrefs.edit().putBoolean(PREF_WAS_RUNNING, value).apply()

    var bootAutostart: Boolean
        get() = appPrefs.getBoolean(PREF_BOOT_AUTOSTART, false)
        set(value) = appPrefs.edit().putBoolean(PREF_BOOT_AUTOSTART, value).apply()

    val decryptFailed: Boolean
        get() = lastDecryptFailed

    fun toSecretsJson(): String {
        return JSONObject().apply {
            put("api_key", apiKey)
            put("qq_token", qqToken)
            put("bot_token", botToken)
        }.toString()
    }

    fun saveAllSecrets(apiKey: String, qqToken: String, botToken: String): Boolean = synchronized(LOCK) {
        val entries = listOf(
            KEY_API_KEY to apiKey.trim(),
            KEY_QQ_TOKEN to qqToken.trim(),
            KEY_BOT_TOKEN to botToken.trim()
        )
        fun encryptBatch(key: SecretKey): Map<String, String?> {
            val out = LinkedHashMap<String, String?>(entries.size)
            for ((k, plain) in entries) {
                out[k] = if (plain.isEmpty()) {
                    null
                } else {
                    Base64.encodeToString(doEncrypt(key, plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
                }
            }
            return out
        }

        val encoded: Map<String, String?> = try {
            encryptBatch(getOrCreateKey(forceRecreate = false))
        } catch (e: Exception) {
            when (e) {
                is KeyPermanentlyInvalidatedException,
                is UnrecoverableKeyException,
                is KeyStoreException -> {
                    Log.w("SecretStore", "KeyStore key invalid during batch save, recreating", e)
                    try {
                        encryptBatch(getOrCreateKey(forceRecreate = true))
                    } catch (e2: Exception) {
                        Log.w("SecretStore", "Batch encrypt failed after key recreate", e2)
                        return@synchronized false
                    }
                }
                is GeneralSecurityException, is ProviderException -> {
                    Log.w("SecretStore", "Batch encrypt failed", e)
                    return@synchronized false
                }
                else -> throw e
            }
        }

        val ed = secretPrefs.edit()
        for ((k, v) in encoded) {
            if (v == null) ed.remove(k) else ed.putString(k, v)
        }
        val ok = ed.commit()
        if (ok) lastDecryptFailed = false
        ok
    }

    private fun getOrCreateKey(forceRecreate: Boolean = false): SecretKey = synchronized(LOCK) {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!forceRecreate && ks.containsAlias(KEY_ALIAS)) {
            val existing = ks.getKey(KEY_ALIAS, null)
            if (existing is SecretKey) return@synchronized existing
        }
        if (forceRecreate && ks.containsAlias(KEY_ALIAS)) {
            runCatching { ks.deleteEntry(KEY_ALIAS) }
        }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        keyGen.generateKey()
    }

    private fun encrypt(prefKey: String, plain: String) = synchronized(LOCK) {
        if (plain.isEmpty()) {
            secretPrefs.edit().remove(prefKey).apply()
            return@synchronized
        }
        val bytes = plain.toByteArray(Charsets.UTF_8)
        val blob = try {
            doEncrypt(getOrCreateKey(forceRecreate = false), bytes)
        } catch (_: KeyPermanentlyInvalidatedException) {
            runCatching { doEncrypt(getOrCreateKey(forceRecreate = true), bytes) }.getOrNull()
        } catch (_: UnrecoverableKeyException) {
            runCatching { doEncrypt(getOrCreateKey(forceRecreate = true), bytes) }.getOrNull()
        } catch (e: KeyStoreException) {
            Log.w("SecretStore", "KeyStore encrypt failed", e)
            runCatching { doEncrypt(getOrCreateKey(forceRecreate = true), bytes) }.getOrNull()
        } catch (e: GeneralSecurityException) {
            Log.w("SecretStore", "Cipher encrypt failed", e)
            null
        } catch (e: ProviderException) {
            Log.w("SecretStore", "KeyStore provider failed", e)
            null
        }
        if (blob != null) {
            secretPrefs.edit().putString(prefKey, Base64.encodeToString(blob, Base64.NO_WRAP)).apply()
        }
    }

    private fun doEncrypt(key: SecretKey, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain)
        return ByteArray(1 + iv.size + ciphertext.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(ciphertext, 0, this, 1 + iv.size, ciphertext.size)
        }
    }

    private fun decrypt(prefKey: String): String = synchronized(LOCK) {
        val encoded = secretPrefs.getString(prefKey, null) ?: return@synchronized ""
        try {
            val blob = Base64.decode(encoded, Base64.NO_WRAP)
            if (blob.size < 2) return@synchronized ""
            val ivLen = blob[0].toInt() and 0xFF
            if (blob.size <= 1 + ivLen) return@synchronized ""
            val iv = blob.copyOfRange(1, 1 + ivLen)
            val ciphertext = blob.copyOfRange(1 + ivLen, blob.size)
            val key = getOrCreateKey(forceRecreate = false)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w("SecretStore", "Failed to decrypt stored credential '$prefKey' (key invalidated or restored?)", e)
            lastDecryptFailed = true
            ""
        }
    }

    companion object {
        private val LOCK = Any()
        @Volatile
        private var lastDecryptFailed: Boolean = false
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_ALIAS = "her_master_key_v1"
        private const val SECRET_PREFS = "her_secrets_v1"
        private const val APP_PREFS = "her_app_prefs"

        private const val KEY_API_KEY = "api_key"
        private const val KEY_QQ_TOKEN = "qq_token"
        private const val KEY_BOT_TOKEN = "bot_token"

        private const val PREF_LAST_MODE = "last_mode"
        private const val PREF_WAS_RUNNING = "was_running"
        private const val PREF_BOOT_AUTOSTART = "boot_autostart"
    }
}
