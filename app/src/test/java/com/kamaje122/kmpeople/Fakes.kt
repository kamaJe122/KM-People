package com.kamaje122.kmpeople

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.Person as P
import androidx.test.core.app.ApplicationProvider
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.data.Person
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import org.json.JSONArray
import org.json.JSONObject
import org.robolectric.Shadows.shadowOf
import javax.crypto.spec.SecretKeySpec

/** 測試用的假資料。人名、電話全部虛構，不可以放真人的資料。 */
val app: KmApp get() = ApplicationProvider.getApplicationContext()
const val T0 = 1_760_000_000_000L

fun fakeKeystore() { SecretBox.keyProvider = { SecretKeySpec(ByteArray(32) { it.toByte() }, "AES") } }

fun person(name: String, id: String = "p-$name", real: String = "", nick: String = "", phone: String = "", ig: String = "", line: String = "", tags: String = "", birthday: String = "", child: Boolean = false) =
    Person(id, name, real, nick, phone, instagram = ig, line = line, tags = tags, birthday = birthday, child = child)

/** 一般通知：只有標題和內文 */
fun plain(c: Context, title: String?, text: String?, at: Long = T0, category: String? = null, channel: String = "ch", sub: String? = null, f: NotificationCompat.Builder.() -> Unit = {}): Notification =
    NotificationCompat.Builder(c, channel).setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle(title).setContentText(text).setWhen(at).setShowWhen(true)
        .setCategory(category).setSubText(sub).apply(f).build()

/** 收尾：背景工作全部停下來才關資料庫，不然還在查詢的會踩到已經關掉的資料庫 */
fun shutdown(vararg scopes: CoroutineScope) {
    scopes.forEach { it.cancel() }
    val end = System.currentTimeMillis() + 10_000
    while (scopes.any { !it.coroutineContext.job.isCompleted }) {
        check(System.currentTimeMillis() < end) { "背景工作停不下來" }
        shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5)
    }
    // 取消的查詢可能還在背景開資料庫，這時直接關會互相卡死：先等它開好
    app.db.openHelper.writableDatabase; app.db.close()
}

/** 對話格式：(發言者，null 是我自己；內容；時間) */
fun styled(c: Context, lines: List<Triple<String?, String, Long>>, group: String? = null, shortcut: String? = null, reply: Boolean = false): Notification {
    val me = P.Builder().setName("我").build()
    val s = NotificationCompat.MessagingStyle(me).setConversationTitle(group).setGroupConversation(group != null)
    lines.forEach { (who, t, at) -> s.addMessage(t, at, who?.let { P.Builder().setName(it).setKey("k-$it").build() }) }
    val b = NotificationCompat.Builder(c, "messages").setSmallIcon(android.R.drawable.ic_dialog_email).setStyle(s).setCategory(Notification.CATEGORY_MESSAGE)
    if (shortcut != null) b.setShortcutId(shortcut)
    return if (reply) b.build().replyable(c) else b.build()
}

/** 加上「回覆」按鈕 */
fun Notification.replyable(c: Context): Notification {
    val pi = PendingIntent.getBroadcast(c, 7, Intent("reply.test").setPackage(c.packageName), PendingIntent.FLAG_MUTABLE)
    return Notification.Builder.recoverBuilder(c, this).addAction(Notification.Action.Builder(null, "回覆", pi).addRemoteInput(RemoteInput.Builder("text").setLabel("回覆").build()).build()).build()
}

/** 假的 Notion：欄位形狀照官方格式，內容虛構。 */
class FakeNotion(val rows: List<JSONObject> = sampleRows()) : AutoCloseable {
    val calls = mutableListOf<String>()
    var tooMany = 0
    var status = 200
    private val socket = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
    val base = "http://127.0.0.1:${socket.localPort}"
    private val worker = kotlin.concurrent.thread(isDaemon = true) {
        while (!socket.isClosed) runCatching { socket.accept().use(::serve) }
    }
    override fun close() = socket.close()

    private fun serve(s: java.net.Socket) {
        val i = s.getInputStream(); val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) { val c = i.read(); if (c < 0) return; head.append(c.toChar()) }
        val lines = head.trim().lines(); val (method, path) = lines[0].split(' ')
        val h = lines.drop(1).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val body = i.readNBytes(h["content-length"]?.toInt() ?: 0).decodeToString().ifEmpty { "{}" }
        calls += "$method $path ${h["notion-version"]}"
        var extra = ""
        val (code, out) = when {
            h["authorization"] != "Bearer ntn_good_token" -> 401 to """{"object":"error","status":401,"code":"unauthorized","message":"API token is invalid."}"""
            status != 200 -> status to """{"object":"error","status":$status}"""
            tooMany > 0 -> { tooMany--; extra = "Retry-After: 1\r\n"; 429 to """{"object":"error","code":"rate_limited"}""" }
            path == "/v1/search" -> 200 to page(listOf(db("ds-other", "讀書清單", "書名"), db("ds-1", "人脈存摺", "Phone", "LINE", "出生年月日")), body)
            path == "/v1/data_sources/ds-1/query" -> 200 to page(rows, body)
            "/children" in path -> 200 to page(listOf(block("paragraph", "喜歡喝無糖綠"), block("to_do", "還他雨傘")), "{}")
            else -> 404 to """{"object":"error","code":"object_not_found"}"""
        }
        val b = out.toByteArray()
        s.getOutputStream().apply { write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\n${extra}Content-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
    }

    private fun page(all: List<JSONObject>, body: String): String {
        val from = JSONObject(body).optString("start_cursor").toIntOrNull() ?: 0; val to = minOf(from + 100, all.size)
        return JSONObject().put("object", "list").put("results", JSONArray(all.subList(from, to))).put("has_more", to < all.size).put("next_cursor", if (to < all.size) "$to" else JSONObject.NULL).toString()
    }
    private fun db(id: String, name: String, vararg f: String) = JSONObject().put("object", "data_source").put("id", id).put("title", rich(name)).put("properties", JSONObject().apply { f.forEach { put(it, JSONObject().put("type", "rich_text")) } })
    private fun block(type: String, t: String) = JSONObject().put("type", type).put(type, JSONObject().put("rich_text", rich(t)))
}

fun rich(t: String) = JSONArray().put(JSONObject().put("plain_text", t))
private fun prop(type: String, v: Any?) = JSONObject().put("id", "x").put("type", type).put(type, v ?: JSONObject.NULL)
private fun multi(vararg s: String) = prop("multi_select", JSONArray(s.map { JSONObject().put("name", it) }))

fun row(id: String, name: String, phone: String? = null, birthday: String? = null, tags: List<String> = emptyList(), real: String = "", nick: String = "", company: String = "", idNo: String = "", income: Double? = null, ig: String? = null, line: String? = null, address: String = "", parent: String? = null, friends: List<String> = emptyList(), icon: String? = null): JSONObject =
    JSONObject().put("object", "page").put("id", id).put("url", "https://app.notion.com/p/$id").put("last_edited_time", "2026-01-01T00:00:00.000Z").put("icon", icon?.let { JSONObject().put("type", "emoji").put("emoji", it) } ?: JSONObject.NULL).put(
        "properties", JSONObject()
            .put("年齡", prop("formula", JSONObject().put("type", "number").put("number", 30)))
            .put("星座", prop("formula", JSONObject().put("type", "string").put("string", "雙魚座")))
            .put("公司", if (company.isEmpty()) multi() else multi(company)).put("認識關係", multi(*tags.toTypedArray()))
            .put("Phone", prop("phone_number", phone)).put("LINE", prop("url", line)).put("Instagram", prop("url", ig)).put("Email", prop("email", null))
            .put("出生年月日", prop("date", birthday?.let { JSONObject().put("start", it).put("end", JSONObject.NULL) }))
            .put("地址", prop("rich_text", if (address.isEmpty()) JSONArray() else rich(address))).put("身分證字號", prop("rich_text", if (idNo.isEmpty()) JSONArray() else rich(idNo)))
            .put("月收入", prop("number", income)).put("姓名", prop("rich_text", if (real.isEmpty()) JSONArray() else rich(real))).put("綽號", prop("rich_text", if (nick.isEmpty()) JSONArray() else rich(nick)))
            .put("所屬人", prop("relation", JSONArray(listOfNotNull(parent).map { JSONObject().put("id", it) }))).put("共同朋友", prop("relation", JSONArray(friends.map { JSONObject().put("id", it) })))
            .put("人脈紅綠燈", prop("select", JSONObject().put("name", "🟢 常聯絡"))).put("今天有互動", prop("button", JSONObject()))
            .put("斗內總額", prop("rollup", JSONObject().put("type", "number").put("number", 0))).put("通訊錄", JSONObject().put("id", "title").put("type", "title").put("title", if (name.isEmpty()) JSONArray() else rich(name))),
    )

fun sampleRows(): List<JSONObject> {
    fun id(n: Int) = "00000000-0000-0000-0000-%012d".format(n)
    return listOf(
        row(id(1), "陳小明", "0900-000-001", "1995-03-05", listOf("大學同學", "羽球"), nick = "阿明", company = "好日子設計", idNo = "A100000001", income = 52000.0, ig = "https://www.instagram.com/ming.example/", address = "台中市測試路 1 號", friends = listOf(id(2))),
        row(id(2), "Mia 林美雅", "0900-000-002", "1998-12-27", listOf("同事"), company = "好日子設計"),
        row(id(3), "王大華", null, null, listOf("客戶"), nick = "華哥、大華"),
        row(id(4), "結婚紀念日", null, "2020-05-20", parent = id(1)),
        row(id(5), ""),
    ) + (6..230).map { row(id(it), "測試員" + "甲乙丙丁戊己庚辛壬癸"[it % 10] + "號$it", tags = listOf("測試")) }
}
