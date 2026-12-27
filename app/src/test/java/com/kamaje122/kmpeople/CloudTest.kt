package com.kamaje122.kmpeople

import android.app.job.JobScheduler
import android.content.Intent
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Status
import com.kamaje122.kmpeople.core.Cloud
import com.kamaje122.kmpeople.core.CloudException
import com.kamaje122.kmpeople.core.DriveKey
import com.kamaje122.kmpeople.core.GoogleKey
import com.kamaje122.kmpeople.core.Pass
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.data.Backup
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/** 假的 Google 登入＋雲端硬碟：一樣會過期、會拒絕、會斷線。 */
class FakeDrive : AutoCloseable, DriveKey {
    class Item(val id: String, val meta: JSONObject, var bytes: ByteArray = ByteArray(0), var trashed: Boolean = false) {
        fun prop(k: String) = meta.optJSONObject("appProperties")?.optString(k).orEmpty()
        val name: String get() = meta.getString("name")
    }
    val items = java.util.Collections.synchronizedList(mutableListOf<Item>()); val log = java.util.Collections.synchronizedList(mutableListOf<String>())
    var why: CloudException? = null; var good = "t1"; var cached = "t1"; var revoked = ""
    /** 下一個符合的請求回這個錯誤 */
    var fail: Triple<String, Int, String>? = null
    var dropAfterPut = false
    private val open = HashMap<String, Item>(); private var n = 0
    private val socket = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
    private val base = "http://127.0.0.1:${socket.localPort}"
    init { FakeWorkspace.allowPatch(); kotlin.concurrent.thread(isDaemon = true) { while (!socket.isClosed) runCatching { socket.accept().use(::serve) } } }

    fun plug(a: KmApp) { a.cloud.key = this; a.cloud.base = base; Cloud.wait = 1 }
    fun live(kind: String) = synchronized(items) { items.filter { !it.trashed && it.prop("km") == kind } }
    override fun get(mail: String): Pass { why?.let { throw it }; return Pass.Ok(cached) }
    override fun answer(data: Intent?): Pass = get("")
    override fun forget(token: String) { if (cached == token) cached = good }
    override fun revoke(mail: String) { revoked = mail }
    override fun close() = socket.close()

    private fun serve(s: Socket) {
        val i = s.getInputStream(); val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) { val c = i.read(); if (c < 0) return; head.append(c.toChar()) }
        val lines = head.trim().lines(); val (method, full) = lines[0].split(' ')
        val h = lines.drop(1).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val b = i.readNBytes(h["content-length"]?.toInt() ?: 0); val path = full.substringBefore('?')
        val q = full.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        log += "$method $path"
        fun send(code: Int, text: String, extra: String = "") = s.getOutputStream().run { val o = text.toByteArray(); write("HTTP/1.1 $code X\r\n${extra}Content-Length: ${o.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(o); flush() }
        fail?.let { (what, code, why) -> if ("$method $path".startsWith(what)) { fail = null; return send(code, """{"error":{"code":$code,"errors":[{"reason":"$why"}]}}""") } }
        if (method != "PUT" && h["authorization"] != "Bearer $good") return send(401, "{}")
        fun make(o: JSONObject) = Item("f${++n}", o)
        when {
            path == "/drive/v3/about" -> send(200, """{"user":{"emailAddress":"me@example.com"}}""")
            method == "POST" && path == "/drive/v3/files" -> { val x = make(JSONObject(b.decodeToString())); items += x; send(200, """{"id":"${x.id}"}""") }
            method == "POST" && path == "/upload/drive/v3/files" -> { check(q["uploadType"] == "resumable"); val x = make(JSONObject(b.decodeToString())); open[x.id] = x; send(200, "", "Location: $base/upload/drive/v3/files?upload_id=${x.id}\r\n") }
            method == "PUT" -> { val x = open.remove(q["upload_id"])!!; x.bytes = b; items += x; if (dropAfterPut) { dropAfterPut = false; return }; send(200, """{"id":"${x.id}"}""") }
            method == "PATCH" -> { items.first { it.id == path.substringAfterLast('/') }.trashed = JSONObject(b.decodeToString()).getBoolean("trashed"); send(200, "{}") }
            path == "/drive/v3/files" -> {
                val ask = q["q"]!!; val props = Regex("key='(\\w+)' and value='([^']*)'").findAll(ask).map { it.groupValues[1] to it.groupValues[2] }.toList(); val dir = Regex("'(\\w+)' in parents").find(ask)?.groupValues?.get(1)
                check("trashed=false" in ask && q["orderBy"] == "createdTime desc")
                val hit = synchronized(items) { items.reversed().filter { x -> !x.trashed && props.all { (k, v) -> x.prop(k) == v } && (dir == null || x.meta.optJSONArray("parents")?.optString(0) == dir) } }
                send(200, JSONObject().put("files", JSONArray(hit.map { JSONObject().put("id", it.id).put("appProperties", it.meta.optJSONObject("appProperties")) })).toString())
            }
            else -> items.firstOrNull { it.id == path.substringAfterLast('/') }?.let { send(200, """{"id":"${it.id}","trashed":${it.trashed}}""") } ?: send(404, "{}")
        }
    }
}

@RunWith(RobolectricTestRunner::class)
class CloudTest {
    private lateinit var d: FakeDrive
    private val s get() = app.settings.current
    private fun run(force: Boolean = false) = runBlocking { app.cloud.run(force) }
    private fun lineFile(t: String, name: String = "[LINE] 與小明的聊天.txt") = File(app.cacheDir, name).apply { writeText(t) }

    @Before fun up() {
        fakeKeystore(); d = FakeDrive(); d.plug(app); SecretBox.setBackupPass(app, "secret1")
        runBlocking { app.recorder.record("com.discord", styled(app, listOf(Triple("阿德", "上線嗎", System.currentTimeMillis())), shortcut = "d1"), System.currentTimeMillis()); app.cloud.turnOn("t1") }
    }
    @After fun down() { d.close(); shutdown(app.scope) }

    @Test fun `備份是加密的，而且還原得回來`() {
        assertFalse(run()); val f = d.live("backup").single(); val text = f.bytes.decodeToString()
        assertFalse(text.contains("上線嗎")); assertEquals("上線嗎", Backup.import(text, "secret1").messages.single().text)
        assertEquals("KM 人脈", d.live("root").single().name); assertEquals(d.live("root").single().id, f.meta.getJSONArray("parents").getString(0))
        assertEquals("me@example.com", s.cloudMail); assertTrue(s.cloudAt > 0)
        val calls = d.log.size; run(); assertEquals("一天一次", calls, d.log.size)
        assertNotNull(app.getSystemService(JobScheduler::class.java).getPendingJob(Cloud.JOB))
    }

    @Test fun `留最近七天，同一天只留最新的，不動別支手機的`() {
        run(); val dir = d.live("root").single().id
        fun put(phone: String, day: String) = FakeDrive.Item("x$phone$day", JSONObject().put("name", "b").put("parents", JSONArray().put(dir)).put("appProperties", JSONObject().put("km", "backup").put("phone", phone).put("day", day)))
        val first = d.live("backup").single()
        d.items.addAll(0, (1..9).map { put(s.cloudId, "2020-01-0$it") } + (1..9).map { put("other", "2020-01-0$it") })
        run(true)
        assertTrue(first.trashed); assertEquals(7, d.live("backup").count { it.prop("phone") == s.cloudId }); assertEquals(9, d.live("backup").count { it.prop("phone") == "other" })
        assertFalse(d.items.first { it.id == "x${s.cloudId}2020-01-09" }.trashed); assertTrue(d.items.first { it.id == "x${s.cloudId}2020-01-03" }.trashed)
    }

    @Test fun `LINE 檔斷線會留著，之後補傳，不會重複`() {
        run(); app.cloud.add(lineFile("一")); d.fail = Triple("PUT", 503, "x"); assertTrue(run()); assertTrue(s.cloudWhy.isNotEmpty()); assertEquals(1, app.cloud.waiting.value); assertEquals(0, d.live("line").size)
        d.dropAfterPut = true; assertTrue(run()); assertEquals(1, app.cloud.waiting.value)
        assertFalse(run()); assertEquals("", s.cloudWhy); assertEquals(0, app.cloud.waiting.value); assertEquals("一", d.live("line").single().bytes.decodeToString())
        app.cloud.add(lineFile("一")); app.cloud.add(lineFile("二")); run(); assertEquals(listOf("一", "二"), d.live("line").map { it.bytes.decodeToString() })
    }

    @Test fun `通行證過期會自己換；要重新登入時會說`() {
        d.good = "t2"; assertFalse(run()); assertEquals(1, d.live("backup").size); assertFalse(s.cloudLogin)
        d.why = CloudException("Google 要你重新登入", login = true); assertFalse(run(true)); assertTrue(s.cloudLogin); assertTrue(Cloud.trouble(s)); assertTrue(s.cloud)
        d.why = null; runBlocking { app.cloud.turnOn("t2") }; assertFalse(s.cloudLogin); run(true); assertEquals(1, d.live("root").size)
    }

    @Test fun `常見的錯誤講得清楚`() {
        d.fail = Triple("GET /drive/v3/about", 403, "accessNotConfigured"); assertFalse(run()); assertTrue(s.cloudWhy.contains("Google Drive API")); assertFalse(Cloud.trouble(s.copy(cloudAt = System.currentTimeMillis())))
        d.fail = Triple("POST /upload", 403, "storageQuotaExceeded"); run(); assertEquals("你的 Google 雲端空間滿了", s.cloudWhy)
        d.fail = Triple("GET /drive/v3/files", 429, "rateLimitExceeded"); assertFalse(run()); assertEquals("", s.cloudWhy)
        assertTrue(GoogleKey.why(ApiException(Status(10))).message!!.contains("SHA-1")); assertTrue(GoogleKey.why(ApiException(Status(7))).retry)
    }

    @Test fun `資料夾被丟掉就重開一個；手機是空的不上傳`() {
        run(); d.live("root").single().trashed = true; run(true); assertEquals(1, d.live("root").size); assertEquals(d.live("root").single().id, s.cloudDir)
        val had = d.live("backup").size; runBlocking { app.db.dao().clearAll() }; assertFalse(run(true)); assertEquals(had, d.live("backup").size)
    }

    @Test fun `關掉之後什麼都不留，雲端的檔案還在`() {
        run(); app.cloud.add(lineFile("一")); runBlocking { app.wipe() }
        assertFalse(s.cloud); assertEquals("", SecretBox.backupPass(app)); assertFalse(File(app.filesDir, "outbox").exists()); assertEquals("me@example.com", d.revoked)
        assertNull(app.getSystemService(JobScheduler::class.java).getPendingJob(Cloud.JOB)); assertEquals(1, d.live("backup").size)
        val calls = d.log.size; run(true); assertEquals(calls, d.log.size)
    }

    @Test fun `匯入 LINE 之後自動上傳`() {
        run(); val uri = android.net.Uri.parse("content://jp.naver.line.files/7"); val text = "[LINE] 與小明的聊天記錄\n\n2025/03/01（六）\n下午03:00\t小明\t週末有空嗎"
        org.robolectric.Shadows.shadowOf(app.contentResolver).registerInputStream(uri, text.byteInputStream())
        runBlocking { app.importer.read(uri); app.importer.save("") }
        val end = System.currentTimeMillis() + 5_000; while (d.live("line").isEmpty() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertEquals(text, d.live("line").single().bytes.decodeToString())
    }
}
