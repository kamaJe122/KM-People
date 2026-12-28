package com.kamaje122.kmpeople.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 對話備份：聊天室、訊息、誰是誰。一定要設密碼。
 * 個人資料不放進來，因為隨時可以從 Notion 重新讀。
 */
object Backup {
    class BadPassword : Exception("密碼不對，或檔案已損壞")
    data class Content(val rooms: List<ChatRoom>, val messages: List<Message>, /** 分類、註記、常用回覆這些自己加的 */ val own: JSONObject = JSONObject())

    private const val FORMAT = "km-people-backup"
    private const val ROUNDS = 150_000

    fun export(rooms: List<ChatRoom>, messages: List<Message>, password: String, own: JSONObject = JSONObject()): String {
        require(password.length >= 6) { "密碼至少要 6 個字" }
        val body = JSONObject().put("rooms", JSONArray(rooms.map(::json))).put("messages", JSONArray(messages.map(::json))).put("own", own)
        val zip = java.io.ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(body.toString().toByteArray()) } }.toByteArray()
        val salt = random(16); val iv = random(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv)) }
        return JSONObject().put("format", FORMAT).put("version", 1).put("salt", b64(salt)).put("iv", b64(iv)).put("data", b64(c.doFinal(zip))).toString()
    }

    fun import(text: String, password: String): Content {
        val o = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.optString("format") == FORMAT } ?: throw IllegalArgumentException("這不是本 App 的備份檔")
        val body = try {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(password, un64(o.getString("salt"))), GCMParameterSpec(128, un64(o.getString("iv")))) }
            JSONObject(GZIPInputStream(c.doFinal(un64(o.getString("data"))).inputStream()).use { String(it.readBytes()) })
        } catch (e: Exception) { throw BadPassword() }
        val rooms = body.getJSONArray("rooms").map {
            ChatRoom(
                it.getString("id"), it.getString("p"), it.getString("n"), it.optBoolean("g"), it.optString("who").ifEmpty { null }, it.optBoolean("auto"), it.optBoolean("no"),
                it.optLong("first"), it.optLong("last"), it.optString("text"), it.optBoolean("out"), 0, it.optBoolean("pin"), it.optString("alias"),
            )
        }.filter { Platform.of(it.platform) != null }
        val ids = rooms.mapTo(HashSet()) { it.id }
        return Content(rooms, body.getJSONArray("messages").map {
            Message(0, it.getString("r"), it.optString("s"), it.getString("t"), it.getLong("at"), it.optBoolean("o"), it.optInt("k"), it.getString("u"))
        }.filter { it.roomId in ids }, body.optJSONObject("own") ?: JSONObject())
    }

    private fun json(r: ChatRoom) = JSONObject().put("id", r.id).put("p", r.platform).put("n", r.name).put("g", r.isGroup).put("who", r.personId ?: "").put("auto", r.autoLinked)
        .put("no", r.noAuto).put("first", r.firstAt).put("last", r.lastAt).put("text", r.lastText).put("out", r.lastOut).put("pin", r.pinned).put("alias", r.alias)
    private fun json(m: Message) = JSONObject().put("r", m.roomId).put("s", m.sender).put("t", m.text).put("at", m.at).put("o", m.out).put("k", m.kind).put("u", m.uniq)

    private fun <T> JSONArray.map(f: (JSONObject) -> T): List<T> = (0 until length()).map { f(getJSONObject(it)) }
    private fun random(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun un64(s: String) = Base64.decode(s, Base64.NO_WRAP)
    private fun key(p: String, salt: ByteArray) = SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(p.toCharArray(), salt, ROUNDS, 256)).encoded, "AES")
}
