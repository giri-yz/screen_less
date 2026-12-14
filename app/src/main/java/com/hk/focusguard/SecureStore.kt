package com.hk.focusguard

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * All app data (limits, reel counts, settings) lives in one file encrypted with
 * AES-256-GCM. The key is created inside the Android Keystore (hardware-backed
 * on most phones) and can never be read out, not even by this app.
 */
object SecureStore {
    private const val ALIAS = "focusguard_store_key"
    private const val FILE = "store.enc"
    private const val IV_LEN = 12
    private val lock = Any()
    private var cache: JSONObject? = null
    private var secretKey: SecretKey? = null

    private fun key(): SecretKey {
        secretKey?.let { return it }
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        val k = existing ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
        secretKey = k
        return k
    }

    private fun load(ctx: Context): JSONObject {
        cache?.let { return it }
        val f = File(ctx.filesDir, FILE)
        var obj = JSONObject()
        if (f.exists()) {
            try {
                val bytes = f.readBytes()
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_LEN))
                val plain = c.doFinal(bytes, IV_LEN, bytes.size - IV_LEN)
                obj = JSONObject(String(plain, Charsets.UTF_8))
            } catch (e: Exception) {
                obj = JSONObject()
            }
        } else {
            migrateOldPrefs(ctx, obj)
        }
        cache = obj
        return obj
    }

    /** v1.0 kept limits in plain SharedPreferences: move them in and wipe the old file. */
    private fun migrateOldPrefs(ctx: Context, obj: JSONObject) {
        val old = ctx.getSharedPreferences("limits", Context.MODE_PRIVATE)
        val all = old.all
        if (all.isEmpty()) return
        for ((k, v) in all) obj.put(k, v)
        save(ctx, obj)
        old.edit().clear().apply()
    }

    private fun save(ctx: Context, obj: JSONObject) {
        try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key())
            val out = c.iv + c.doFinal(obj.toString().toByteArray(Charsets.UTF_8))
            val tmp = File(ctx.filesDir, "$FILE.tmp")
            tmp.writeBytes(out)
            val dest = File(ctx.filesDir, FILE)
            if (!tmp.renameTo(dest)) {
                dest.writeBytes(out)
                tmp.delete()
            }
        } catch (e: Exception) {
            // Keep working from the in-memory copy if the write fails
        }
    }

    fun getInt(ctx: Context, key: String, def: Int): Int = synchronized(lock) { load(ctx).optInt(key, def) }

    fun getString(ctx: Context, key: String, def: String): String =
        synchronized(lock) { load(ctx).optString(key, def) }

    fun has(ctx: Context, key: String): Boolean = synchronized(lock) { load(ctx).has(key) }

    fun edit(ctx: Context, block: (JSONObject) -> Unit) {
        synchronized(lock) {
            val o = load(ctx)
            block(o)
            save(ctx, o)
        }
    }
}
