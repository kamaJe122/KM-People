package com.kamaje122.kmpeople

import android.app.Notification
import android.content.Intent
import com.kamaje122.kmpeople.core.ChangedElsewhere
import com.kamaje122.kmpeople.core.Matcher
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.core.Tel
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.notify.NotificationParser
import com.kamaje122.kmpeople.notify.Parsed
import com.kamaje122.kmpeople.notion.Field
import com.kamaje122.kmpeople.notion.NotionParser
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Discord 按鈕、WhatsApp、簡訊，以及把帳號寫回 Notion。號碼和帳號都是虛構的。 */
@RunWith(RobolectricTestRunner::class)
class PlatformsTest {
    private val WA = "com.whatsapp"; private val SMS = "com.google.android.apps.messaging"
    private val dao get() = app.db.dao(); private val rec get() = app.recorder
    private fun with(p: Person, vararg f: Pair<String, String>) = p.copy(fields = NotionParser.toJson(f.map { Field(it.first, "url", it.second) }))
    private fun chat(pkg: String, n: Notification) = NotificationParser.parse(pkg, n, T0) as Parsed.Chat
    private fun skip(pkg: String, n: Notification) = (NotificationParser.parse(pkg, n, T0) as Parsed.Skip).reason

    @Before fun up() { fakeKeystore(); ReplyHub.clear() }
    @After fun down() = shutdown(app.scope)

    @Test fun `欄位名稱認得出是哪個平台`() {
        mapOf("Discord" to Platform.DC, "DC 帳號" to Platform.DC, "discord 網址" to Platform.DC, "Facebook" to Platform.FB, "臉書連結" to Platform.FB, "Threads" to Platform.THREADS, "WhatsApp" to Platform.WHATSAPP, "LINE ID" to Platform.LINE, "IG" to Platform.IG)
            .forEach { (n, p) -> assertEquals(n, p, NotionParser.platformOf(n, "url")) }
        listOf("網站", "Phone", "公司", "備註").forEach { assertNull(it, NotionParser.platformOf(it, "url")) }; assertNull(NotionParser.platformOf("Discord", "relation"))
    }

    @Test fun `每個平台的網址`() {
        val p = person("甲", phone = "0912-000-001", ig = "ming.example"); fun link(x: Platform, vararg f: Pair<String, String>) = ReplyHub.webLink(x, with(p, *f))
        assertEquals("https://discord.com/channels/@me/123456789012345678", link(Platform.DC, "Discord" to "https://discord.com/channels/@me/123456789012345678"))
        assertEquals("https://discord.com/users/123456789012345678", link(Platform.DC, "Discord" to "discord.com/users/123456789012345678")); assertEquals("https://discord.com/users/123456789012345678", link(Platform.DC, "DC" to "123456789012345678"))
        assertNull(link(Platform.DC, "Discord" to "小熊")); assertNull(link(Platform.DC)); assertNull(link(Platform.DC, "Discord" to "https://discord.com.example.org/users/1"))
        assertEquals("https://m.me/ming.example", link(Platform.FB, "FB" to "ming.example")); assertEquals("https://www.facebook.com/profile.php?id=1000", link(Platform.FB, "Facebook" to "https://www.facebook.com/profile.php?id=1000"))
        assertEquals("https://www.threads.com/@ming.example", link(Platform.THREADS)); assertEquals("https://www.threads.com/@other", link(Platform.THREADS, "Threads" to "@other"))
        assertEquals("https://wa.me/886912000001", link(Platform.WHATSAPP)); assertEquals("https://wa.me/85291234567", link(Platform.WHATSAPP, "WhatsApp" to "+852 9123 4567")); assertEquals("0912000001", link(Platform.SMS))
    }

    @Test fun `按 Discord 先用 Discord 開，按簡訊打開簡訊`() {
        val p = with(person("甲", phone = "0912-000-001"), "Discord" to "https://discord.com/users/123456789012345678"); val sh = shadowOf(app); sh.clearNextStartedActivities()
        assertNull(ReplyHub.open(app, Platform.DC, null, p)); sh.nextStartedActivity.let { assertEquals("com.discord", it.`package`); assertEquals("https://discord.com/users/123456789012345678", it.dataString) }
        assertNull(ReplyHub.open(app, Platform.SMS, null, p)); sh.nextStartedActivity.let { assertEquals(Intent.ACTION_SENDTO, it.action); assertEquals("smsto:0912000001", it.dataString) }
    }

    @Test fun `電話的各種寫法是同一支`() {
        listOf("0912-000-001", "+886 912 000 001", "+886 0912000001", "886912000001", "00886912000001", "\u202A+886 912-000-001\u202C").forEach { assertEquals(it, "0912000001", Tel.only(it)) }
        assertEquals("+85291234567", Tel.only("+852 9123 4567")); assertNull(Tel.only("陳小明")); assertNull(Tel.only("68168"))
    }

    @Test fun `只有號碼的簡訊和 WhatsApp，用電話認人`() {
        val a = person("陳小明", phone = "0912-000-001"); val b = person("Mia", phone = "0912000002"); val c = person("Ian", phone = "0912 000 002")
        fun m(n: String, p: Platform) = Matcher.match(p, n, n, listOf(a, b, c))
        assertEquals("p-陳小明", m("+886 912 000 001", Platform.WHATSAPP).auto); assertTrue(m("0912000001", Platform.SMS).sure)
        m("0912000002", Platform.SMS).let { assertNull(it.auto); assertEquals(setOf("p-Mia", "p-Ian"), it.suggestions.toSet()) }; assertNull(m("0912000009", Platform.SMS).auto)
    }

    @Test fun `WhatsApp 和簡訊跟其他平台合在同一個人`() = runBlocking {
        dao.upsertPeople(listOf(person("陳小明", phone = "0912-000-001")))
        rec.record("jp.naver.line.android", plain(app, "陳小明", "LINE 的"), T0)
        rec.record(WA, styled(app, listOf(Triple("+886 912 000 001", "WhatsApp 的", T0 + 9000)), shortcut = "w1"), T0 + 9000)
        rec.record(SMS, styled(app, listOf(Triple("0912000001", "簡訊的", T0 + 20000)), shortcut = "s1"), T0 + 20000)
        assertEquals(setOf("line", "wa", "sms"), dao.rooms().filter { it.personId == "p-陳小明" }.map { it.platform }.toSet()); assertEquals(3, dao.messages().size)
    }

    @Test fun `WhatsApp 名字後面的則數會變，還是同一間`() = runBlocking {
        chat(WA, plain(app, "羽球團 (3 則訊息)", "六點")).let { assertEquals("羽球團", it.name) }; assertEquals("Ming", chat(WA, plain(app, "~Ming (2 new messages)", "hi")).name); assertEquals("王大華（公司）", chat(WA, plain(app, "王大華（公司）", "hi")).name)
        rec.record(WA, plain(app, "羽球團 (2 messages)", "一"), T0); rec.record(WA, plain(app, "羽球團 (3 messages)", "二", at = T0 + 9000), T0 + 9000); assertEquals(1, dao.rooms().size)
        assertTrue(skip(WA, plain(app, "WhatsApp", "正在檢查新訊息")).contains("系統通知"))
    }

    @Test fun `驗證碼簡訊不留下來`() {
        assertEquals("驗證碼不記錄", skip(SMS, plain(app, "銀行", "您的驗證碼是 482913，請勿告訴他人"))); assertEquals("驗證碼不記錄", skip(SMS, styled(app, listOf(Triple("Google", "G-482913 is your Google verification code", T0)))))
        assertEquals("驗證碼怎麼收不到", chat(SMS, plain(app, "陳小明", "驗證碼怎麼收不到")).messages.single().text); assertEquals("明天 3 點", chat(SMS, styled(app, listOf(Triple("陳小明", "明天 3 點", T0)))).messages.single().text)
    }

    @Test fun `填 Discord：沒有欄位就先新增，再寫進那個人`() = runBlocking {
        SecretBox.setToken(app, "ntn_good_token"); val url = "https://discord.com/users/123456789012345678"
        FakeWorkspace().use { w ->
            app.sync.base = w.base; app.editor.settle = 1; app.settings.update { it.copy(notionDb = FakeWorkspace.DB) }; app.sync.run()
            val id = NotionParser.id(w.pid(1)); fun me() = runBlocking { dao.person(id)!! }
            app.editor.saveAccount(id, Platform.DC, "", url)
            assertEquals("url", w.schema.getValue("Discord").getString("type")); assertEquals(url, me().account(Platform.DC)); assertEquals("0900-000-001", me().phone)
            // 第二個人不會再新增一欄；別人改過會先擋下來
            val n = w.schema.size; app.editor.saveAccount(NotionParser.id(w.pid(2)), Platform.DC, "", "小熊"); assertEquals(n, w.schema.size)
            try { app.editor.saveAccount(id, Platform.DC, "", "別的"); fail() } catch (e: ChangedElsewhere) { assertEquals(listOf(url), e.now["Discord"]) }
            // WhatsApp 和簡訊各寫各的，不會互相蓋掉
            app.editor.saveAccount(id, Platform.WHATSAPP, "", "+852 9123 4567"); app.editor.saveAccount(id, Platform.SMS, "0900-000-001", "0911-000-000")
            assertEquals("0911-000-000", me().phone); assertEquals("+852 9123 4567", me().account(Platform.WHATSAPP))
        }
    }

    @Test fun `一個平台好幾個帳號：每一個都認得，都是同一個人`() = runBlocking {
        listOf("Instagram 2" to Platform.IG, "LINE ID2" to Platform.LINE, "DC 帳號 3" to Platform.DC, "IG帳號2" to Platform.IG).forEach { (n, p) -> assertEquals(n, p, NotionParser.platformOf(n, "url")) }; assertNull(NotionParser.platformOf("網站 2", "url"))
        val p = person("陳小明", phone = "0912-000-001", ig = "ming.example").copy(fields = NotionParser.toJson(listOf(Field("Instagram 3", "url", "ming.c"), Field("Instagram 2", "url", "https://instagram.com/ming.work"), Field("Phone 2", "phone_number", "0912-000-009"), Field("緊急聯絡人電話", "phone_number", "0912-000-777"), Field("Discord", "url", "甲甲、乙乙"))))
        assertEquals(listOf("ming.example", "https://instagram.com/ming.work", "ming.c"), p.accounts(Platform.IG)); assertEquals(p.accounts(Platform.IG), p.accounts(Platform.THREADS)); assertEquals(listOf("甲甲", "乙乙"), p.accounts(Platform.DC)); assertEquals(listOf("0912-000-001", "0912-000-009"), p.accounts(Platform.WHATSAPP))
        dao.upsertPeople(listOf(p, person("Mia"))); var t = T0
        listOf("ming.example", "ming.work").forEachIndexed { i, n -> t += 9000; rec.record("com.instagram.android", styled(app, listOf(Triple(n, "IG $i", t)), shortcut = "ig$i"), t) }
        listOf("0912000001", "0912000009").forEachIndexed { i, n -> t += 9000; rec.record(SMS, styled(app, listOf(Triple(n, "簡訊 $i", t)), shortcut = "s$i"), t) }
        assertEquals(4, dao.rooms().size); assertTrue(dao.rooms().all { it.personId == p.id && !it.autoLinked })
        rec.record(SMS, styled(app, listOf(Triple("0912000777", "我是他媽媽", t)), shortcut = "sm"), t); assertNull(dao.rooms().single { it.name == "0912000777" }.personId)
        val th = com.kamaje122.kmpeople.ui.ChatThread(p.id, p, dao.rooms().filter { it.personId != null })
        assertEquals(setOf("IG・ming.example", "IG・ming.work", "簡訊・0912000001", "簡訊・0912000009"), th.chats.map(th::label).toSet())
        th.doors(Platform.IG).let { d -> assertEquals(3, d.size); assertEquals("https://instagram.com/ming.work", d.single { it.room?.name == "ming.work" }.account); assertEquals("ming.c", d.single { it.room == null }.account) }
        // 名字一模一樣的兩個帳號，用編號分；看不出是哪個帳號就不亂開
        val a = dao.rooms().first { it.name == "ming.work" }.copy(id = "a", name = "小明", firstAt = 1); val b = a.copy(id = "b", firstAt = 2); val two = com.kamaje122.kmpeople.ui.ChatThread(p.id, p, listOf(b, a)); assertEquals(listOf("IG・小明（1）", "IG・小明（2）"), listOf(a, b).map(two::label)); assertNull(Matcher.accountOf(p, a, true))
        // 只填了一個帳號、卻有兩間：對不上的那間不能冒用
        val one = person("乙", ig = "ming.work"); val th2 = com.kamaje122.kmpeople.ui.ChatThread(one.id, one, listOf(a, a.copy(id = "c", name = "ming.work")))
        assertEquals(mapOf("小明" to "", "ming.work" to "ming.work"), th2.doors(Platform.IG).associate { it.room!!.name to it.account })
    }

    @Test fun `再加一個帳號：開第二欄，不動原本的`() = runBlocking {
        SecretBox.setToken(app, "ntn_good_token")
        FakeWorkspace().use { w ->
            app.sync.base = w.base; app.editor.settle = 1; app.settings.update { it.copy(notionDb = FakeWorkspace.DB) }; app.sync.run(); val e = app.editor
            val id = NotionParser.id(w.pid(1)); fun me() = runBlocking { dao.person(id)!! }
            e.saveAccount(id, Platform.IG, "", "ming.example"); val old = me().instagram
            e.saveAccount(id, Platform.IG, "", "ming.work", extra = true); assertEquals("url", w.schema.getValue("Instagram 2").getString("type")); assertEquals(listOf(old, "ming.work"), me().own(Platform.IG))
            e.saveAccount(id, Platform.IG, "", "ming.three", extra = true); assertEquals(3, me().own(Platform.IG).size); assertTrue("Instagram 3" in w.schema)
            try { e.saveAccount(id, Platform.IG, "", "@Ming.Work", extra = true); fail() } catch (x: com.kamaje122.kmpeople.notion.NotionException) { assertTrue(x.message!!.contains("已經有")) }
            // 只改、只刪那一個；空出來的格子下次再用
            e.saveAccount(id, Platform.IG, "ming.work", "ming.new"); assertEquals(listOf(old, "ming.new", "ming.three"), me().own(Platform.IG)); e.saveAccount(id, Platform.IG, "ming.new", ""); assertEquals(listOf(old, "ming.three"), me().own(Platform.IG))
            val n = w.schema.size; e.saveAccount(id, Platform.IG, "", "ming.again", extra = true); assertEquals(n, w.schema.size); assertEquals(listOf(old, "ming.again", "ming.three"), me().own(Platform.IG))
            try { e.saveAccount(id, Platform.IG, "早就沒了", "x"); fail() } catch (x: com.kamaje122.kmpeople.notion.NotionException) { assertTrue(x.message!!.contains("已經沒有")) }
            e.saveAccount(id, Platform.SMS, "", "0900-000-888", extra = true); assertEquals(listOf("0900-000-001", "0900-000-888"), me().own(Platform.SMS)); assertEquals("0900-000-001", me().phone)
        }
    }

    @Test fun `WhatsApp 那一格是電話類型，也不會被當成電話`() {
        val o = row("00000000-0000-0000-0000-000000000001", "甲"); o.getJSONObject("properties").put("WhatsApp", JSONObject().put("id", "w").put("type", "phone_number").put("phone_number", "+852 9123 4567"))
        NotionParser.people(listOf(o)) { it }.single().let { assertEquals("", it.phone); assertEquals("+852 9123 4567", it.account(Platform.WHATSAPP)) }
    }
}
