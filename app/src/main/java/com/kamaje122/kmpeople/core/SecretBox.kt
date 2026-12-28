package com.kamaje122.kmpeople.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 用手機內建的金鑰庫（Android Keystore）加密：Notion 金鑰、Google 地圖金鑰、身分證字號、收入。
 * 金鑰本身拿不出這支手機，把檔案複製走也解不開。
 */
object SecretBox {
    private const val ALIAS = "km_people_v1"
    /** 測試環境沒有金鑰庫，由測試換掉 */
    var keyProvider: () -> SecretKey = ::keystoreKey

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
            generateKey()
        }
    }

    @Synchronized
    fun seal(plain: String): String {
        if (plain.isEmpty()) return ""
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, keyProvider()) }
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    /** 解不開（換手機、金鑰被清掉）時回傳空字串。 */
    @Synchronized
    fun open(sealed: String): String = if (sealed.isEmpty()) "" else runCatching {
        val b = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(128, b, 0, 12)) }
        String(c.doFinal(b, 12, b.size - 12))
    }.getOrDefault("")

    // ── Notion 金鑰 ──
    private fun prefs(c: Context) = c.getSharedPreferences("km_secret", Context.MODE_PRIVATE)
    fun token(c: Context): String = open(prefs(c).getString("notion", "")!!)
    /** 自動備份用的密碼：每天要用，所以得存在手機裡 */
    fun backupPass(c: Context): String = open(prefs(c).getString("backup", "")!!)
    fun setBackupPass(c: Context, p: String) { prefs(c).edit().putString("backup", seal(p)).commit() }
    /** 使用者自己的 Google 地圖金鑰 */
    fun mapsKey(c: Context): String = open(prefs(c).getString("maps", "")!!)
    fun setMapsKey(c: Context, k: String) { prefs(c).edit().putString("maps", seal(k)).commit() }
    fun setToken(c: Context, t: String) { prefs(c).edit().putString("notion", seal(t.trim())).commit() }
}
