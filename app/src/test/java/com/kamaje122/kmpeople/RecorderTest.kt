package com.kamaje122.kmpeople

import com.kamaje122.kmpeople.core.PeopleSync
import com.kamaje122.kmpeople.core.Recorder
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.core.SyncState
import com.kamaje122.kmpeople.data.Backup
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.notion.NotionException
import com.kamaje122.kmpeople.notion.NotionParser
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.screens.looksLikeContacts
import com.kamaje122.kmpeople.ui.screens.matches
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class RecorderTest {
    private val LINE = "jp.naver.line.android"; private val IG = "com.instagram.android"
    private val dao get() = app.db.dao(); private val rec get() = app.recorder

    @Before fun up() { fakeKeystore(); ReplyHub.clear() }
    @After fun down() { app.scope.cancel(); app.db.close() }

    @Test fun `不同平台的同一個人合在一間`() = runBlocking {
        dao.upsertPeople(listOf(person("陳小明", ig = "ming.example")))
        rec.record(LINE, plain(app, "陳小明", "明天幾點"), T0); rec.record(IG, styled(app, listOf(Triple("ming.example", "照片好讚", T0 + 9000)), shortcut = "x"), T0 + 9000)
        val rows = dao.ofPerson("p-陳小明", 50).first()
        assertEquals(listOf("照片好讚", "明天幾點"), rows.map { it.text }); assertEquals(listOf("ig", "line"), rows.map { it.platform })
        assertTrue(dao.rooms().all { it.unread == 1 }); assertEquals(mapOf("line" to true, "ig" to false), dao.rooms().associate { it.platform to it.autoLinked })
    }

    @Test fun `通知重複出現不會記兩次`() = runBlocking {
        val n = styled(app, listOf(Triple("陳小明", "一", T0), Triple("陳小明", "二", T0 + 1000)))
        assertEquals(2, rec.record(LINE, n, T0 + 1000)); assertEquals(0, rec.record(LINE, n, T0 + 9000))
        assertEquals(1, rec.record(LINE, styled(app, listOf(Triple("陳小明", "一", T0), Triple("陳小明", "二", T0 + 1000), Triple("陳小明", "二", T0 + 20_000))), T0 + 20_000))
        assertEquals(3, dao.messages().size); assertEquals(3, dao.rooms().single().unread)
    }

    @Test fun `從這裡回的訊息，原 App 再放進通知時不會變兩則`() = runBlocking {
        rec.record(LINE, styled(app, listOf(Triple("陳小明", "在嗎", T0))), T0)
        val room = dao.rooms().single().id; rec.sent(room, "在"); val at = dao.messages().last().at
        rec.record(LINE, styled(app, listOf(Triple("陳小明", "在嗎", T0), Triple(null, "在", at + 800))), at + 800)
        assertEquals(listOf("在嗎", "在"), dao.messages().map { it.text }); assertEquals(0, dao.rooms().single().unread); assertTrue(dao.rooms().single().lastOut)
    }

    @Test fun `有時有代號有時只有名字，都進同一間；同名的兩個人不會混在一起`() = runBlocking {
        rec.record(LINE, plain(app, "小美", "一"), T0); rec.record(LINE, styled(app, listOf(Triple("小美", "二", T0 + 60_000)), shortcut = "u1"), T0 + 60_000)
        assertEquals(1, dao.rooms().size)
        // 又來一個同名、代號不同的人：不能混進同一間；原本那位也還認得
        rec.record(LINE, styled(app, listOf(Triple("小美", "三", T0 + 90_000)), shortcut = "u2"), T0 + 90_000); rec.record(LINE, styled(app, listOf(Triple("小美", "四", T0 + 99_000)), shortcut = "u1"), T0 + 99_000)
        assertEquals(listOf(listOf("一", "二", "四"), listOf("三")), dao.rooms().filter { it.platform == "line" }.sortedBy { it.firstAt }.map { r -> dao.messages().filter { it.roomId == r.id }.map { it.text } })
        rec.record(IG, styled(app, listOf(Triple("小美", "A", T0)), shortcut = "u1"), T0); rec.record(IG, styled(app, listOf(Triple("小美", "B", T0)), shortcut = "u2"), T0)
        assertEquals(2, dao.rooms().count { it.platform == "ig" })
    }

    @Test fun `認錯人可以拆開，之後不會又自動配回去`() = runBlocking {
        dao.upsertPeople(listOf(person("陳小明"), person("陳小明的同事阿德", "p2")))
        rec.record(LINE, plain(app, "陳小明", "嗨"), T0); val id = dao.rooms().single().id
        rec.detach(id); rec.rematch(); rec.record(LINE, plain(app, "陳小明", "哈囉", at = T0 + 99_000), T0 + 99_000); assertNull(dao.room(id)!!.personId)
        rec.assign(id, "p2"); assertEquals(2, dao.ofPerson("p2", 9).first().size); assertFalse(dao.room(id)!!.autoLinked)
    }

    @Test fun `先收到訊息，後來才連 Notion 也認得出來`() = runBlocking {
        rec.record(LINE, plain(app, "陳小明", "嗨"), T0); assertNull(dao.rooms().single().personId)
        dao.upsertPeople(listOf(person("陳小明"))); rec.rematch(); assertEquals("p-陳小明", dao.rooms().single().personId)
    }

    @Test fun `群組獨立一間，不會配給任何人`() = runBlocking {
        dao.upsertPeople(listOf(person("羽球團員們"))); rec.record(LINE, styled(app, listOf(Triple("陳小明", "衝", T0)), group = "羽球團員們"), T0)
        val r = dao.rooms().single(); assertTrue(r.isGroup); assertNull(r.personId); assertEquals("陳小明：衝", r.lastText)
    }

    @Test fun `設定關掉的不記`() = runBlocking {
        app.settings.update { it.copy(off = setOf("line"), groups = false, activity = false) }
        rec.record(LINE, plain(app, "陳小明", "嗨"), T0); rec.record("com.discord", styled(app, listOf(Triple("小熊", "嗨", T0)), group = "群"), T0); rec.record("com.instagram.barcelona", plain(app, "Threads", "ming.example 回覆了你"), T0)
        assertEquals(0, dao.messages().size); assertEquals(3, rec.traces.value.size); assertTrue(rec.traces.value.none { it.ok })
    }

    @Test fun `正在看的聊天室不會有紅點`() = runBlocking {
        dao.upsertPeople(listOf(person("陳小明"))); rec.watching = "p-陳小明"; rec.record(LINE, plain(app, "陳小明", "嗨"), T0); assertEquals(0, dao.rooms().single().unread)
    }

    @Test fun `保留期限和刪除`() = runBlocking {
        val day = 86_400_000L
        rec.record(LINE, plain(app, "陳小明", "很久以前", at = T0 - 40 * day), T0); rec.record(LINE, plain(app, "陳小明", "最近"), T0)
        assertEquals(0, rec.prune(T0)); app.settings.update { it.copy(keepDays = 30) }; assertEquals(1, rec.prune(T0)); assertEquals("最近", dao.messages().single().text)
        rec.deleteMessage(dao.messages().single().id, dao.rooms().single().id); assertEquals("", dao.rooms().single().lastText)
    }

    @Test fun `有回覆按鈕才能直接回`() = runBlocking {
        rec.record(LINE, plain(app, "陳小明", "嗨"), T0); val id = dao.rooms().single().id
        assertFalse(id in ReplyHub.live.value); assertNotNull(ReplyHub.send(app, id, "x"))
        rec.record(LINE, styled(app, listOf(Triple("陳小明", "在嗎", T0 + 60_000)), reply = true), T0 + 60_000)
        assertTrue(id in ReplyHub.live.value); assertNull(ReplyHub.send(app, id, "在"))
    }

    @Test fun `貼文互動就算有回覆按鈕也不能直接回，免得私訊變成公開留言`() = runBlocking {
        rec.record("com.instagram.barcelona", plain(app, "Threads", "ming.example 回覆了你的串文：笑死").replyable(app), T0)
        val r = dao.rooms().single(); assertTrue(Recorder.isActivity(r)); assertFalse(r.id in ReplyHub.live.value); assertNotNull(ReplyHub.send(app, r.id, "祕密"))
    }

    // ── Notion ──

    @Test fun `Notion 整本讀進來，再讀一次保留置頂`() = runBlocking {
        FakeNotion().use { f ->
            app.sync.base = f.base; SecretBox.setToken(app, "ntn_good_token"); f.tooMany = 1
            val dbs = app.sync.api().databases(); assertEquals("ds-1", dbs.maxBy(::looksLikeContacts).id)
            app.settings.update { it.copy(notionDb = "ds-1", notionDbName = "人脈存摺") }
            assertEquals(228, (app.sync.run() as SyncState.Done).people)
            val all = dao.people(); assertEquals(229, all.size); val p = all.first { it.name == "陳小明" }
            assertEquals("0900-000-001", p.phone); assertEquals("1995-03-05", p.birthday); assertEquals("阿明", p.nick); assertEquals(listOf("大學同學", "羽球"), p.tagList); assertEquals("好日子設計", p.job); assertEquals("台中市測試路 1 號", p.address)
            val open = NotionParser.fromJson(p.fields); assertEquals("Mia 林美雅", open.first { it.name == "共同朋友" }.value); assertEquals("30", open.first { it.name == "年齡" }.value); assertTrue(open.none { it.name in setOf("身分證字號", "月收入", "今天有互動", "通訊錄") })
            // 機密欄位在資料庫裡看不到原文
            assertFalse(p.toString().contains("A100000001")); assertFalse(p.toString().contains("52,000")); assertEquals("A100000001", NotionParser.fromJson(SecretBox.open(p.secrets)).first { it.name == "身分證字號" }.value)
            val day = all.first { it.name == "結婚紀念日" }; assertTrue(day.child); assertEquals(p.id, day.parent)
            assertTrue(f.calls.count { "query" in it } >= 3); assertTrue(f.calls.all { it.endsWith("2025-09-03") })
            assertEquals("喜歡喝無糖綠\n☐ 還他雨傘", app.sync.notes(p).notes)
            dao.upsertPeople(listOf(dao.person(p.id)!!.copy(pinned = true))); app.sync.run(); dao.person(p.id)!!.let { assertTrue(it.pinned); assertTrue(it.notes.isNotEmpty()) }
        }
    }

    @Test fun `Notion 刪掉的人會消失，對話還在`() = runBlocking {
        app.settings.update { it.copy(notionDb = "ds-1") }; SecretBox.setToken(app, "ntn_good_token")
        FakeNotion().use { app.sync.base = it.base; app.sync.run() }
        rec.record(LINE, plain(app, "王大華", "合約好了"), T0)
        FakeNotion(sampleRows().filter { "王大華" !in it.toString() }).use { app.sync.base = it.base; app.sync.run() }
        val p = dao.people().first { it.name == "王大華" }; assertTrue(p.gone); assertEquals(1, dao.ofPerson(p.id, 9).first().size)
    }

    @Test fun `Notion 出錯時說人話，而且舊資料還在`() = runBlocking {
        dao.upsertPeople(listOf(person("陳小明"))); app.settings.update { it.copy(notionDb = "ds-1") }
        FakeNotion().use { f ->
            app.sync.base = f.base; SecretBox.setToken(app, "ntn_wrong_token"); (app.sync.run() as SyncState.Failed).let { assertTrue(it.badToken); assertTrue("金鑰不對" in it.message) }
            SecretBox.setToken(app, "ntn_good_token"); f.status = 404; assertTrue("分享" in (app.sync.run() as SyncState.Failed).message)
        }
        FakeNotion(emptyList()).use { app.sync.base = it.base; assertTrue(app.sync.run() is SyncState.Failed) }
        app.sync.base = "http://127.0.0.1:1"; try { app.sync.api().databases(); fail() } catch (e: NotionException) { assertTrue("網路" in e.message!!) }
        assertEquals(1, dao.people().count { !it.gone })
    }

    // ── 備份、時間、搜尋 ──

    @Test fun `備份還原，密碼錯打不開`() = runBlocking {
        dao.upsertPeople(listOf(person("陳小明"))); rec.record(LINE, plain(app, "陳小明", "秘密"), T0)
        val text = Backup.export(dao.rooms(), dao.messages(), "abc123"); assertFalse("秘密" in text)
        try { Backup.import(text, "wrong1"); fail() } catch (_: Backup.BadPassword) { }
        try { Backup.import("{}", "abc123"); fail() } catch (_: IllegalArgumentException) { }
        app.wipe(); assertEquals(0, dao.messages().size); assertEquals("", SecretBox.token(app))
        assertEquals(1, app.restore(Backup.import(text, "abc123"))); assertEquals(0, app.restore(Backup.import(text, "abc123"))); assertEquals("p-陳小明", dao.rooms().single().personId)
    }

    @Test fun `找一句話，特殊符號也安全`() = runBlocking {
        rec.record(LINE, plain(app, "陳小明", "打 8 折 100%"), T0); rec.record(LINE, plain(app, "陳小明", "沒有折扣", at = T0 + 9000), T0)
        assertEquals(1, dao.search("100\\%").size); assertEquals(2, dao.search("折").size)
    }

    @Test fun `生日和日期`() {
        val d = LocalDate.of(2026, 12, 25)
        assertEquals(2 to 28, When.birthday("1998-12-27", d)); assertEquals(0 to 31, When.birthday("1995-12-25", d)); assertEquals(65 to 25, When.birthday("2002-02-28", d)); assertEquals(65, When.birthday("2000-02-29", d)!!.first); assertNull(When.birthday("", d))
        assertEquals("昨天", When.day(d.minusDays(1), d)); assertEquals("12 月 20 日（日）", When.day(LocalDate.of(2026, 12, 20), d))
    }

    @Test fun `用電話、綽號、關係都找得到人`() {
        val p = person("Mia 林美雅", phone = "0900-000-002", nick = "米亞", tags = "同事")
        listOf("mia", "林美雅", "mia林", "米亞", "同事", "000002", "0900-000").forEach { assertTrue(it, p.matches(it)) }; assertFalse(p.matches("陳"))
    }
}
