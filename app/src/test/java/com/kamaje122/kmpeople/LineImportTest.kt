package com.kamaje122.kmpeople

import android.content.Intent
import android.net.Uri
import com.kamaje122.kmpeople.core.ImportState
import com.kamaje122.kmpeople.core.Importer
import com.kamaje122.kmpeople.core.LineExport
import com.kamaje122.kmpeople.core.ReplyHub
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** LINE 匯出檔。對話全部虛構。 */
@RunWith(RobolectricTestRunner::class)
class LineImportTest {
    private val dao get() = app.db.dao(); private val rec get() = app.recorder
    private fun at(s: String) = LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun flat(t: String, f: String = "") = LineExport.parse(t, f).let { c -> c.name to c.lines.map { Triple(it.minute, it.sender, it.text) } }
    private val phone = "\uFEFF[LINE] 與陳小明的聊天記錄\r\n儲存日期： 2025/03/02 09:00\r\n\r\n2025/03/01（六）\r\n上午09:05\t陳小明\t早安\r\n下午12:10\t阿哲\t\"第一行\r\n10:30 這行不是新訊息\r\n說\"\"好\"\"\"\r\n下午12:11\t阿哲\t好\r\n下午12:11\t阿哲\t好\r\n下午12:12\t\t阿哲已收回訊息\r\n\r\n2025/03/02（日）\r\n上午12:01\t陳小明\t[照片]\r\n"

    @Before fun up() {
        fakeKeystore(); ReplyHub.clear()
        // FileProvider 把資料夾記在靜態變數裡，前一條測試的資料夾已經不在了
        (androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>).clear()
    }
    @After fun down() = shutdown(app.scope)

    @Test fun `手機版：換行、連說兩次、收回、半夜十二點`() {
        val (name, l) = flat(phone); assertEquals("陳小明", name)
        assertEquals(listOf(
            Triple(at("2025-03-01T09:05"), "陳小明", "早安"), Triple(at("2025-03-01T12:10"), "阿哲", "第一行\n10:30 這行不是新訊息\n說\"好\""),
            Triple(at("2025-03-01T12:11"), "阿哲", "好"), Triple(at("2025-03-01T12:11"), "阿哲", "好"), Triple(at("2025-03-02T00:01"), "陳小明", "[照片]"),
        ), l)
        assertEquals("阿哲", LineExport.parse(phone).guessMe(""))
    }

    @Test fun `電腦版用空白隔開，名字有空白也分得出來`() {
        val body = (10..25).joinToString("\n") { "20:$it Amy Lin 第$it 句" }
        val (name, l) = flat("2025.03.01 星期六\n20:01 Ray Wu 晚上見\n19:30 開始喔\n$body\n", "[LINE] 與Ray Wu的聊天.txt")
        assertEquals("Ray Wu", name); assertEquals(Triple(at("2025-03-01T20:01"), "Ray Wu", "晚上見\n19:30 開始喔"), l[0]); assertEquals(setOf("Ray Wu", "Amy Lin"), l.map { it.second }.toSet()); assertEquals("第10 句", l[1].third)
    }

    @Test fun `英文版和二十四小時制`() {
        assertEquals("Ray" to listOf(Triple(at("2025-03-01T13:05"), "Ray", "Hi")), flat("[LINE] Chat history with Ray\nSaved on: 3/2/2025, 9:00 AM\n\nSat, 3/1/2025\n1:05 PM\tRay\tHi"))
        assertEquals(at("2025-03-22T09:00"), flat("[LINE] Chat history with Ray\n\nSat, 22/03/2025\n09:00\tRay\tHi").second.single().first)
        assertEquals("羽球團", flat("[LINE] 羽球團的聊天記錄\n\n2025/03/01(六)\n21:00\t甲\t讚").first)
    }

    @Test fun `不是 LINE 的檔案會說；壓縮檔也能讀`() {
        listOf("買菜清單\n蛋\n", "", "[LINE] 與甲的聊天記錄\n").forEach { t -> try { LineExport.parse(t); fail(t) } catch (_: LineExport.NotLine) { } }
        val zip = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { it.putNextEntry(ZipEntry("a.txt")); it.write(phone.toByteArray()) } }.toByteArray()
        assertEquals(5, LineExport.read(zip, "x.zip").lines.size); assertEquals("陳小明", LineExport.read(phone.toByteArray(Charsets.UTF_16LE), "").name)
    }

    @Test fun `併進原本的聊天室，通知記過的不重複，匯入兩次也不變`() = runBlocking {
        dao.upsertPeople(listOf(person("陳小明"))); val line = "jp.naver.line.android"
        rec.record(line, styled(app, listOf(Triple("陳小明", "早安", at("2025-03-01T09:05") + 65_000), Triple(null, "好", at("2025-03-01T12:11") + 5_000), Triple("陳小明", "傳送了照片", at("2025-03-02T00:01") + 2_000), Triple("陳小明", "最新的", at("2025-04-01T00:00"))), shortcut = "u1"), T0)
        val c = LineExport.parse(phone); val r = rec.importLine(c, "阿哲"); assertEquals(2, r.added); assertEquals(3, r.same); assertEquals("p-陳小明", r.key)
        val room = dao.rooms().single(); assertEquals("最新的", room.lastText); assertEquals(1, room.unread.coerceAtMost(1)); assertEquals(6, dao.messages().size); assertEquals(2, dao.messages().count { it.text == "好" && it.out })
        assertEquals(0, rec.importLine(c, "阿哲").added); assertEquals(6, dao.messages().size)
    }

    @Test fun `先匯入，之後的通知接在同一間；群組也是`() = runBlocking {
        val c = LineExport.parse(phone); rec.importLine(c, "阿哲"); val room = dao.rooms().single(); assertEquals("[照片]", room.lastText); assertEquals(0, room.unread); assertNull(room.personId)
        rec.record("jp.naver.line.android", styled(app, listOf(Triple("陳小明", "在嗎", T0)), shortcut = "u9"), T0); assertEquals(1, dao.rooms().size)
        val g = LineExport.parse("[LINE] 羽球團的聊天記錄\n\n2025/03/01(六)\n21:00\t甲\t讚\n21:01\t乙\t好\n21:02\t阿哲\t收到"); assertNull(g.guessMe("")); assertEquals("阿哲", g.guessMe("阿哲"))
        rec.importLine(g, "阿哲"); assertTrue(dao.rooms().single { it.name == "羽球團" }.isGroup)
    }

    @Test fun `超過保留期限的不放進來`() = runBlocking {
        app.settings.update { it.copy(keepDays = 30) }; val r = rec.importLine(LineExport.parse(phone), "阿哲", at("2025-04-01T00:00"))
        assertEquals(1, r.added); assertEquals(4, r.old); app.settings.update { it.copy(keepDays = 0) }
    }

    @Test fun `很長的對話也很快`() = runBlocking {
        val t = buildString { append("[LINE] 與甲的聊天記錄\n\n2025/03/01（六）\n"); repeat(30_000) { append("%02d:%02d\t%s\t第 %d 句\n".format(it / 1250, it % 1250 / 21, if (it % 2 == 0) "甲" else "我", it)) } }
        val start = System.currentTimeMillis(); val r = rec.importLine(LineExport.parse(t), "我"); assertEquals(30_000, r.added); assertEquals(0, rec.importLine(LineExport.parse(t), "我").added)
        assertTrue("${System.currentTimeMillis() - start}", System.currentTimeMillis() - start < 30_000)
    }

    @Test fun `收檔案、匯入、交給雲端硬碟；不能指到自己的檔案`() = runBlocking {
        val uri = Uri.parse("content://jp.naver.line.files/1"); shadowOf(app.contentResolver).registerInputStream(uri, phone.byteInputStream())
        val i = app.importer; i.read(uri); assertTrue("${i.state.value}", i.state.value is ImportState.Ready); i.save("阿哲"); val d = i.state.value as ImportState.Done; assertEquals(5, d.result.added); assertEquals("阿哲", app.settings.current.lineName)
        shadowOf(app).clearNextStartedActivities(); assertTrue(Importer.toDrive(app, d.file))
        shadowOf(app).nextStartedActivity.let { assertEquals("com.google.android.apps.docs", it.`package`); assertEquals("content", it.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!.scheme); assertTrue(it.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) }
        listOf("file:///data/data/x", "content://${app.packageName}.fileprovider/import/a.txt").forEach { i.read(Uri.parse(it)); assertTrue(it, i.state.value is ImportState.Failed) }
        i.clean(System.currentTimeMillis() + 90_000_000L); assertFalse(d.file.exists())
    }
}
