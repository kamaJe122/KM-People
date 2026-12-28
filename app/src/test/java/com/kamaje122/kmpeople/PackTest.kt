package com.kamaje122.kmpeople

import android.net.Uri
import com.kamaje122.kmpeople.core.Media
import com.kamaje122.kmpeople.core.Pack
import com.kamaje122.kmpeople.core.PackState
import com.kamaje122.kmpeople.core.Packed
import com.kamaje122.kmpeople.core.Recorder
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.core.ZipIndex
import com.kamaje122.kmpeople.data.ChatRoom
import com.kamaje122.kmpeople.data.Message
import com.kamaje122.kmpeople.data.Platform
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

fun zip(vararg f: Pair<String, ByteArray>, stored: Boolean = false): ByteArray = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> f.forEach { (n, b) -> z.putNextEntry(ZipEntry(n).apply { if (stored) { method = ZipEntry.STORED; size = b.size.toLong(); crc = CRC32().apply { update(b) }.value } }); z.write(b); z.closeEntry() } } }.toByteArray()
/** Meta 的寫法：中文的每個位元組各當成一個字 */
fun odd(s: String) = String(s.toByteArray(), Charsets.ISO_8859_1)
fun dyi(title: String, vararg m: String, who: List<String> = listOf(title, "阿哲")) = """{"participants":[${who.joinToString { "{\"name\":\"${odd(it)}\"}" }}],"title":"${odd(title)}","messages":[${m.joinToString()}]}""".toByteArray()
fun said(who: String, at: Long, rest: String) = """{"sender_name":"${odd(who)}","timestamp_ms":$at,$rest}"""

/** 平台的下載檔。內容全部虛構，格式照公開的解析程式。 */
@RunWith(RobolectricTestRunner::class)
class PackTest {
    private val dao get() = app.db.dao(); private val packs get() = app.packs
    private val red = png(0xFFFF0000.toInt()); private val blue = png(0xFF0000FF.toInt()); private val green = png(0xFF00FF00.toInt())
    private val ig = "your_instagram_activity/messages/inbox"
    private fun at(s: String) = LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private suspend fun ready(vararg u: Uri): PackState.Ready { packs.reset(); packs.read(u.toList()); val s = packs.state.value; assertTrue("$s", s is PackState.Ready); return s as PackState.Ready }
    private suspend fun all(s: PackState.Ready): Packed { packs.save(s.me, s.threads.map { it.id }.toSet()); val d = packs.state.value as PackState.Done; assertEquals("", d.why); return d.sum }
    private fun bytes(m: Message) = app.media.file(m.file).readBytes()

    @Before fun up() { fakeKeystore(); ReplyHub.clear() }
    @After fun down() = shutdown(app.scope)

    @Test fun `壓縮檔：有壓縮、沒壓縮、中文檔名都讀得到`() {
        val long = ByteArray(300_000) { (it % 97).toByte() }
        listOf(false, true).forEach { st ->
            val f = File(app.cacheDir, "t$st.zip").apply { writeBytes(zip("甲/長.bin" to long, "空.txt" to ByteArray(0), stored = st)) }
            ZipIndex(FileInputStream(f).channel).use { z -> assertEquals(listOf("甲/長.bin", "空.txt"), z.entries.map { it.name }); assertArrayEquals(long, z.open(z.entries[0]).use { it.readBytes() }); assertEquals(0, z.open(z.entries[1]).use { it.readBytes() }.size) }
            f.writeBytes(f.readBytes().let { it.copyOf(it.size - 30) }); assertTrue(runCatching { ZipIndex(FileInputStream(f).channel) }.isFailure)
        }
    }

    @Test fun `IG：補到 Beeper 的「照片」，不重複，再搬一次也不變`() = runBlocking {
        dao.upsertPeople(listOf(person("陳小明")))
        val r = Recorder.roomId(Platform.IG, "陳小明"); dao.upsertRoom(ChatRoom(r, "ig", "陳小明", personId = "p-陳小明", firstAt = T0, lastAt = T0))
        fun bee(id: String, text: String, at: Long, out: Boolean = false) = Message(roomId = r, sender = if (out) "" else "陳小明", text = text, at = at, out = out, uniq = "bp|$id")
        dao.insertAll(listOf(bee("1", "早安", T0), bee("2", "[照片]", T0 + 60_000), bee("3", "分享了連結", T0 + 70_000), bee("4", "[照片]", T0 + 80_000, true)))
        val a = give("ig1.zip", zip("$ig/ming_1/message_1.json" to dyi("陳小明",
            said("陳小明", T0, "\"content\":\"${odd("早安")}\""), said("陳小明", T0 + 60_000, "\"photos\":[{\"uri\":\"$ig/ming_1/photos/2.jpg\"}]"),
            // Beeper 沒讀到的前一張，不能搶走後面那一則的位置
            said("陳小明", T0 + 20_000, "\"photos\":[{\"uri\":\"$ig/ming_1/photos/1.jpg\"}]"),
            said("陳小明", T0 + 70_000, "\"content\":\"${odd("陳小明傳送了附件。")}\",\"share\":{\"link\":\"https://example.com/x\"}"),
            said("陳小明", T0 + 75_000, "\"content\":\"Liked a message\""), said("陳小明", T0 + 76_000, "\"is_unsent\":true,\"content\":\"x\""),
            said("阿哲", T0 + 90_000, "\"audio_files\":[{\"uri\":\"$ig/ming_1/audio/v.mp4\"}]"), said("阿哲", T0 + 95_000, "\"photos\":[{\"uri\":\"$ig/ming_1/photos/none.jpg\"}]")),
            "$ig/ming_1/photos/1.jpg" to blue, "$ig/ming_1/audio/v.mp4" to ByteArray(500) { 1 }))
        // 圖和文字分在兩個壓縮檔
        val b = give("ig2.zip", zip("$ig/ming_1/photos/2.jpg" to red, "$ig/ming_1/message_2.json" to dyi("陳小明", said("阿哲", T0 + 80_000, "\"photos\":[{\"uri\":\"$ig/ming_1/photos/3.jpg\"}]")), "$ig/ming_1/photos/3.jpg" to green))
        val s = ready(a, b); assertEquals(mapOf<Platform?, String>(Platform.IG to "阿哲"), s.me); s.threads.single().let { assertEquals("陳小明", it.name); assertTrue(it.known); assertEquals(4, it.files) }
        val d = all(s); assertEquals(Packed(1, 3, 2, 4, 1, 0), d)
        val m = dao.messages().sortedBy { it.at }; assertEquals(7, m.size); assertEquals(1, dao.rooms().size)
        assertEquals(listOf("早安", "[照片]", "[照片]", "分享了連結", "[照片]", "[語音訊息]", "[照片]"), m.map { it.text })
        assertArrayEquals(blue, bytes(m[1])); assertArrayEquals(red, bytes(m[2])); assertArrayEquals(green, bytes(m[4])); assertTrue(m[4].out && m[5].out && !m[1].out); assertEquals("🎤", Media.icon(m[5].file)); assertEquals("", m[6].file)
        all(ready(a, b)).let { assertEquals(0, it.added); assertEquals(0, it.filled) }; assertEquals(7, dao.messages().size)
    }

    @Test fun `Messenger 加密對話：編號拿掉，和一般下載檔併成同一間`() = runBlocking {
        val sec = """{"participants":["阿哲","王小美"],"threadName":"王小美_3","messages":[{"senderName":"王小美","text":"看","timestamp":$T0,"isUnsent":false,"media":[]},{"senderName":"王小美","text":"","timestamp":${T0 + 5_000},"media":[{"uri":"./media/u-1.jpeg"},{"uri":"Failed to download media"}]},{"senderName":"阿哲","text":"User unsent a message","timestamp":${T0 + 6_000},"isUnsent":true,"media":[]},{"senderName":"阿哲","text":"","timestamp":${T0 + 7_000},"media":[{"uri":"./media/報價.pdf"}]}]}"""
        val s = ready(give("messages.zip", zip("messages/王小美_3.json" to sec.toByteArray(), "messages/settings.json" to "{\"a\":1}".toByteArray(), "media/u-1.jpeg" to red, "media/報價.pdf" to ByteArray(99) { 2 })))
        assertEquals("阿哲", s.me[Platform.FB]); val d = all(s); assertEquals(4, d.added); assertEquals(2, d.files); assertEquals(1, d.lost)
        val m = dao.messages().sortedBy { it.at }; assertArrayEquals(red, bytes(m[1])); assertEquals("[檔案] 報價.pdf", m[3].text); assertEquals("報價.pdf", m[3].fileName)
        all(ready(give("facebook-x.zip", zip("messages/inbox/mei_9/message_1.json" to dyi("王小美", said("王小美", T0 - 99_000, "\"content\":\"hi\"")))))).let { assertEquals(1, it.added) }
        assertEquals(1, dao.rooms().size); assertEquals("fb", dao.rooms().single().platform)
    }

    @Test fun `WhatsApp：各種時間寫法、附件、說明文字`() = runBlocking {
        val t = "2025/3/1 下午3:05 - 訊息和通話經過端對端加密。\n2025/3/1 下午3:05 - 王小美: \u200EIMG-1.jpg (檔案已附加)\n海邊\n2025/3/1 下午3:05 - 阿哲: 好美\n第二行\n2025/3/1 下午3:06 - 阿哲: 合約 v2.pdf (檔案已附加)\n2025/3/1 下午3:07 - 王小美: 看 a.jpg (不是附件)\n"
        val z = zip("與王小美的 WhatsApp 對話.txt" to t.toByteArray(), "IMG-1.jpg" to red, "合約 v2.pdf" to ByteArray(9) { 3 })
        dao.upsertPeople(listOf(person("王小美"))); app.recorder.record("com.whatsapp", styled(app, listOf(Triple("王小美", "📷 照片", at("2025-03-01T15:05") + 30_000)), shortcut = "w"), T0)
        val s = ready(give("與王小美的 WhatsApp 對話.zip", z)); assertEquals("阿哲", s.me[Platform.WHATSAPP]); val d = all(s); assertEquals(1, d.filled); assertEquals(3, d.added)
        val m = dao.messages().sortedBy { it.at }; assertEquals(1, dao.rooms().size); assertArrayEquals(red, bytes(m.single { it.text == "📷 照片" })); assertTrue(m.any { it.text == "好美\n第二行" && it.out }); assertEquals("合約 v2.pdf", m.single { it.fileName.isNotEmpty() }.fileName); assertTrue(m.any { it.text == "看 a.jpg (不是附件)" })
        assertEquals(0, all(ready(give("again.zip", z))).added)
        fun one(x: String) = Pack.rows(x).let { assertEquals(x, 1, it.size); it[0].first }
        assertEquals(at("2025-03-01T15:05"), one("3/1/25, 3:05\u202FPM - Ray: hi".replace('\u202F', ' '))); assertEquals(at("2025-03-01T15:05:12"), one("[2025/3/1 下午3:05:12] Ray: hi")); assertEquals(at("2025-03-22T09:00"), one("22/03/2025, 09:00 - Ray: hi"))
        // 檔名看不出是誰：知道哪個是我，另一個就是他
        val u = ready(give("x.zip", zip("_chat.txt" to "[2025/3/1 下午3:05:12] Ray: hi\n[2025/3/1 下午3:05:13] 阿哲: yo".toByteArray()))); assertEquals("", u.threads.single().name); assertTrue(u.me.isEmpty()); assertEquals("Ray", u.threads.single().title("阿哲"))
    }

    @Test fun `同名的兩個人分開放；HTML、LINE、壞掉的檔案會說`() = runBlocking {
        dao.upsertPeople(listOf(person("小美")))
        val s = ready(give("two.zip", zip("$ig/a_1/message_1.json" to dyi("小美", said("小美", T0, "\"content\":\"a\"")), "$ig/b_2/message_1.json" to dyi("小美", said("小美", T0, "\"content\":\"b\"")), "$ig/g_3/message_1.json" to dyi("羽球團", said("小美", T0, "\"content\":\"g\""), who = listOf("小美", "乙", "阿哲")))))
        assertEquals(1, s.threads.count { it.group }); all(s); assertEquals(3, dao.rooms().size); assertTrue(dao.rooms().filter { !it.isGroup }.all { it.personId == null })
        packs.reset(); packs.read(listOf(give("h.zip", zip("$ig/a_1/message_1.html" to "x".toByteArray())))); assertTrue((packs.state.value as PackState.Failed).why.contains("JSON"))
        packs.reset(); packs.read(listOf(give("l.zip", zip("[LINE] 與甲的聊天.txt" to "[LINE] 與甲的聊天記錄\n\n2025/03/01（六）\n上午09:05\t甲\t早".toByteArray())))); assertTrue(packs.state.value is PackState.Other)
        packs.reset(); packs.read(listOf(give("b.zip", ByteArray(500) { 7 }))); assertTrue(packs.state.value is PackState.Failed)
        packs.reset(); packs.read(listOf(Uri.parse("content://${app.packageName}.fileprovider/media/x"))); assertTrue(packs.state.value is PackState.Failed)
    }

    @Test fun `看不出平台就讓人選；很長的對話也很快`() = runBlocking {
        val many = (0 until 20_000).map { said(if (it % 2 == 0) "甲" else "阿哲", T0 + it * 1_000L, if (it % 10 == 0) "\"photos\":[{\"uri\":\"messages/inbox/a_1/photos/1.jpg\"}]" else "\"content\":\"$it\"") }.toTypedArray()
        val u = give("x.zip", zip("messages/inbox/a_1/message_1.json" to dyi("甲", *many), "messages/inbox/a_1/photos/1.jpg" to red)); val start = System.currentTimeMillis()
        assertEquals(null, ready(u).threads.single().platform); packs.platform(Platform.FB); all(packs.state.value as PackState.Ready).let { assertEquals(20_000, it.added) }
        ready(u); packs.platform(Platform.FB); assertEquals(0, all(packs.state.value as PackState.Ready).added); assertTrue("${System.currentTimeMillis() - start}", System.currentTimeMillis() - start < 40_000)
    }
}
