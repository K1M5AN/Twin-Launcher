package com.twin.launcher

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps small secrets (the SteamGridDB API key, the RetroAchievements Web API key) encrypted on the device.
 *
 *  - The AES key lives in the Android Keystore: other apps can't read it, it can't be copied out of the
 *    phone (on most phones it sits in secure hardware), and it is never part of a backup.
 *  - What is saved in `twin_secret.xml` is only the encrypted text (AES-256-GCM, tied to its name), which is
 *    useless without that Keystore key. That file is also left out of Android backups and phone-to-phone
 *    transfers (see res/xml/backup_rules.xml and data_extraction_rules.xml).
 *  - If a phone can't encrypt, the secret is kept in memory only (Twin asks again after a restart). It is
 *    never saved as plain text.
 *  - If an encrypted value can't be opened any more (restored onto another phone, Keystore reset), it is
 *    dropped and Twin asks again.
 */
object Secret {
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "twin_secret_v1"
    private const val FILE = "twin_secret"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128

    private lateinit var prefs: SharedPreferences
    /** Opened values, kept in memory so reading one never touches the Keystore twice. */
    private val values = HashMap<String, String>()
    /** One thread does all the saving, so two quick changes can never land in the wrong order. */
    private val writer = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    }

    /** The secret, or "" if there is none (or it can't be opened). */
    @Synchronized
    fun get(name: String): String {
        values[name]?.let { return it }
        if (!::prefs.isInitialized) return ""
        val blob = prefs.getString(name, null)
        if (blob == null) { values[name] = ""; return "" }
        return try {
            decrypt(name, blob).also { values[name] = it }
        } catch (e: Exception) {
            // A value that can never be opened again (other phone, reset Keystore, damaged): forget it.
            // Anything else (the Keystore busy for a moment) is tried again next time.
            if (e is GeneralSecurityException || e is IllegalArgumentException) {
                prefs.edit().remove(name).apply()
                values[name] = ""
            }
            ""
        }
    }

    /**
     * Use [value] right away and save it encrypted in the background ("" removes it).
     * [done] gets true when it is saved, false if this phone couldn't encrypt it (it then only lasts
     * until Twin restarts). It runs on the main thread.
     */
    fun put(name: String, value: String, done: (Boolean) -> Unit = {}) {
        val v = value.trim()
        synchronized(this) { values[name] = v }
        writer.execute {
            val ok = try {
                if (v.isEmpty()) prefs.edit().remove(name).apply()
                else prefs.edit().putString(name, encrypt(name, v)).apply()
                true
            } catch (e: Exception) {
                prefs.edit().remove(name).apply()     // never leave an old value (or a plain copy) behind
                false
            }
            main.post { done(ok) }
        }
    }

    /**
     * Move a value that older versions saved as plain text. It works at once, is saved encrypted in the
     * background, and [cleanup] (removing the plain copy) runs afterwards.
     */
    fun adopt(name: String, plain: String, cleanup: () -> Unit) {
        if (prefs.contains(name)) { cleanup(); return }       // already encrypted: only the plain copy is left
        put(name, plain) { cleanup() }
    }

    // ---------------------------------------------------------------- encryption

    private fun key(create: Boolean): SecretKey? {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) return null
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    /** Saved as Base64( ivLength, iv, encrypted text + tag ). The name is mixed in, so values can't be swapped. */
    private fun encrypt(name: String, plain: String): String {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.ENCRYPT_MODE, key(true))
        c.updateAAD(name.toByteArray(Charsets.UTF_8))
        val iv = c.iv
        val body = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(byteArrayOf(iv.size.toByte()) + iv + body, Base64.NO_WRAP)
    }

    private fun decrypt(name: String, blob: String): String {
        val raw = Base64.decode(blob, Base64.NO_WRAP)
        require(raw.isNotEmpty()) { "empty" }
        val n = raw[0].toInt() and 0xFF
        require(n in 12..16 && raw.size > n + 1 + TAG_BITS / 8) { "damaged" }
        val iv = raw.copyOfRange(1, 1 + n)
        val body = raw.copyOfRange(1 + n, raw.size)
        val k = key(false) ?: throw UnrecoverableKeyException("no key")
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(TAG_BITS, iv))
        c.updateAAD(name.toByteArray(Charsets.UTF_8))
        return String(c.doFinal(body), Charsets.UTF_8)
    }
}
