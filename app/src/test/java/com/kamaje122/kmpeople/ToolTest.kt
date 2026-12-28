package com.kamaje122.kmpeople

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.service.notification.NotificationListenerService
import com.kamaje122.kmpeople.core.Links
import com.kamaje122.kmpeople.core.Query
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.core.Tel
import com.kamaje122.kmpeople.core.Words
import com.kamaje122.kmpeople.data.AppSettings
import com.kamaje122.kmpeople.data.Backup
import com.kamaje122.kmpeople.data.Kin
import com.kamaje122.kmpeople.data.Message
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.data.Quick
import com.kamaje122.kmpeople.data.Shift
import com.kamaje122.kmpeople.maps.MapsMcp
import com.kamaje122.kmpeople.maps.Route
import com.kamaje122.kmpeople.maps.TravelMode
import com.kamaje122.kmpeople.notify.Alerts
import com.kamaje122.kmpeople.notify.Quiet
import com.kamaje122.kmpeople.notion.Field
import com.kamaje122.kmpeople.notion.NotionParser
import com.kamaje122.kmpeople.ui.screens.Calendar
import com.kamaje122.kmpeople.ui.screens.Findings
import com.kamaje122.kmpeople.ui.screens.cares
import com.kamaje122.kmpeople.ui.screens.countdown
import com.kamaje122.kmpeople.ui.screens.facets
import com.kamaje122.kmpeople.ui.screens.matches
import com.kamaje122.kmpeople.ui.screens.visits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 百工建議的 46 項：規則的部分。人名、電話、地址全部虛構。 */
@RunWith(RobolectricTestRunner::class)
class ToolTest {
    private val LINE = "jp.naver.line.android"; private val dao get() = app.db.dao()
    private val at = LocalDateTime.of(2026, 12, 23, 10, 0) // 星期三

    @Before fun up() { fakeKeystore() }
    @After fun down() = shutdown(app.scope)
    private fun Person.with(vararg f: Field) = copy(fields = NotionParser.toJson(f.toList()))
    private fun id(w: FakeWorkspace, n: Int) = NotionParser.id(w.pid(n))
    private fun moment(t: String) = Words.moment(t, at)?.let { Triple(it.date.toString(), it.time?.toString(), it.rest) }
    private fun marks(t: String) = Words.marks(t).map { it.kind to it.text }

    @Test fun `看懂日期和時間`() {
        assertEquals(Triple("2026-12-26", "15:00", "看屋"), moment("週六下午三點看屋"))
        assertEquals(Triple("2026-12-24", "19:30", "吃飯"), moment("明天晚上7點半吃飯"))
        assertEquals("2027-01-03" to null, moment("1/3 要交")!!.let { it.first to it.second })
        assertEquals(Triple("2026-12-31", "18:00", "4位"), moment("12月31日 18:00，4位"))
        assertEquals("2026-12-28", moment("下週一開會")!!.first); assertEquals("2026-12-24" to "00:00", moment("今天晚上12點")!!.let { it.first to it.second })
        assertEquals("2026-12-23" to "15:00", moment("下午三點見")!!.let { it.first to it.second }); assertEquals("2026-12-24" to "09:00", moment("早上九點見")!!.let { it.first to it.second })
        listOf("好的", "快一點", "我有兩點要說", "一百元", "比數 3:2", "有一點貴", "25:70").forEach { assertNull(it, moment(it)) }
    }
    @Test fun `標顏色：日期、時間、人數、地址、網址`() {
        assertEquals(listOf(Words.Kind.WHEN to "12/31", Words.Kind.WHEN to "晚上7點", Words.Kind.PEOPLE to "4位"), marks("12/31 晚上7點 4位"))
        assertEquals("中山路 10 號", Words.place("我在中山路 10 號等你")); assertEquals("台中市西屯區測試路一段100號5樓", Words.place("地址是台中市西屯區測試路一段100號5樓"))
        assertEquals(listOf("https://example.com/a?b=1"), Words.links("看這個https://example.com/a?b=1，謝謝")); assertEquals(listOf("https://example.com/a"), Words.links("(https://example.com/a)."))
        assertTrue(marks("好的謝謝").isEmpty()); assertTrue(marks("老人家說路上小心").isEmpty())
    }
    @Test fun `地址：路名和行政區`() {
        assertEquals("中山區測試路 2 號", Words.road("104 台北市中山區測試路 2 號")); assertEquals("中山區", Words.district("104 台北市中山區測試路 2 號")); assertEquals("中壢區", Words.district("桃園市中壢區測試路 1 號")); assertNull(Words.district("測試路 1 號"))
        val p = person("甲").copy(address = "臺北市中山路 1 號"); assertTrue(p.matches("中山路")); assertTrue(p.matches("台北市")); assertFalse(p.matches("中正路")); assertFalse(p.matches("！！"))
    }
    @Test fun `搜尋條件`() {
        val q = Query.of("from:小美 platform:line 2026/12 報價"); assertEquals(listOf("報價", "小美", Platform.LINE, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1)), listOf(q.words, q.who, q.platform, q.from, q.until))
        assertEquals("小美 說的・LINE・2026/12", q.said); assertEquals("6/5 開會", Query.of("6/5 開會").words); assertFalse(Query.of("你好嗎").filtered); assertEquals("", Query.of("from:").words); assertEquals(Platform.IG, Query.of("平台：ig").platform)
        runBlocking {
            app.recorder.record(LINE, styled(app, listOf(Triple("小美", "報價給你", T0), Triple("阿德", "報價呢", T0 + 1)), group = "專案", shortcut = "g"), T0)
            app.recorder.record("com.instagram.android", styled(app, listOf(Triple("小美", "報價單", T0)), shortcut = "i"), T0)
            assertEquals(3, dao.search("報價").size); assertEquals("報價給你", dao.search("報價", "line", "小美").single().text); assertEquals(0, dao.search("報價", from = T0 + 100).size)
        }
    }
    @Test fun `家長、分類這些記號，合併和備份都還在`() {
        app.marks.update("p1") { it.copy(folder = "專案 A", warn = "棄單 2 次", kin = listOf(Kin("p2", "媽媽"))) }; app.marks.update("r1") { it.copy(vip = true) }
        app.marks.update("p1", listOf("r1")) { it.copy(due = "2026-12-31", dueWhat = "初稿") }
        assertEquals(setOf("p1"), app.marks.state.value.keys); assertTrue(app.marks.of("p1").vip)
        app.settings.update { it.copy(replies = listOf(Quick("運費 60 元", "運費 寄送")), folders = listOf("專案 A"), searches = listOf("報價")) }
        val c = Backup.import(Backup.export(emptyList(), emptyList(), "abc123456", app.own()), "abc123456")
        runBlocking { app.wipe(); assertTrue(app.marks.state.value.isEmpty()); app.restore(c) }
        app.marks.of("p1").let { assertEquals(listOf("專案 A", "棄單 2 次", "2026-12-31", "媽媽"), listOf(it.folder, it.warn, it.due, it.kin.single().role)) }
        assertTrue(app.settings.current.replies.any { it.words == listOf("運費", "寄送") }); assertTrue("專案 A" in app.settings.current.folders); assertTrue("報價" in app.settings.current.searches)
    }
    @Test fun `交件日、來往次數、忌口`() {
        val today = LocalDate.now()
        assertTrue(countdown(today.plusDays(2).toString(), "初稿")!!.let { "2 天" in it.first && it.second }); assertTrue("今天" in countdown(today.toString(), "")!!.first); assertNull(countdown("", ""))
        assertTrue("3" in visits(List(3) { today.minusDays(it.toLong()).toString() })); assertEquals("", visits(emptyList()))
        assertEquals(1, person("甲").with(Field("忌口", "rich_text", "不吃牛"), Field("備註", "rich_text", "愛吃牛"), Field("過敏", "rich_text", "")).cares().size)
        assertEquals(mapOf("認識關係" to listOf("買方", "VIP"), "行政區" to listOf("中山區"), "班級" to listOf("高一甲")), person("甲", tags = listOf("買方", "VIP").joinToString(Person.SEP)).copy(address = "台北市中山區測試路").with(Field("班級", "select", "高一甲")).facets())
    }
    @Test fun `行事曆先填好日期時間`() {
        val i = Calendar.intent(Calendar.moment("週六下午三點看屋", at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())!!, "林大福", "週六下午三點看屋")
        val start = i.getLongExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0); assertEquals(Intent.ACTION_INSERT, i.action); assertEquals("2026-12-26T15:00", java.time.Instant.ofEpochMilli(start).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString())
    }
    @Test fun `資料檢查：重複、共用電話、少一碼、沒電話`() {
        val f = Findings.of(listOf(person("林大福", "a", phone = "0912-000-001"), person("林大福", "b", phone = "+886912000001"), person("太太", "c", phone = "0933000003"), person("先生", "d", phone = "0933-000-003"), person("少碼", "e", phone = "0912-000-01"), person("沒有", "f")))
        assertEquals(listOf("a", "b"), f.twins.single().map { it.id }); assertEquals(listOf("c", "d"), f.shared.single().second.map { it.id }); assertEquals("e", f.odd.single().first.id); assertTrue("少 1 碼" in f.odd.single().second); assertEquals("f", f.none.single().id)
        listOf("02-2345-6789", "+1 415 555 0100", "0912000001", "02-2345-6789 #12", "0912-000-001 / 02-2345-6789").forEach { assertNull(it, Tel.odd(it)) }
    }
    @Test fun `今天路線：每次去最近的，不多查`() {
        val x = mapOf("家" to 0, "甲" to 9, "乙" to 2, "丙" to 5); var n = 0
        val (order, legs) = Route.nearest("家", listOf("甲", "乙", "丙")) { a, b -> n++; MapsMcp.Way(kotlin.math.abs(x[a]!! - x[b]!!) * 60, 1000) }
        assertEquals(listOf("乙", "丙", "甲"), order); assertEquals(listOf(2, 3, 4), legs.map { it.minutes }); assertEquals(Route.asks(3), n)
        val u = android.net.Uri.parse(Route.link("測試路 1 號", listOf("甲路 1 號", "乙路&2 號", "丙路 3 號"), TravelMode.DRIVE)); assertEquals("丙路 3 號", u.getQueryParameter("destination")); assertEquals("甲路 1 號|乙路&2 號", u.getQueryParameter("waypoints")); assertEquals("測試路 1 號", u.getQueryParameter("origin"))
    }
    @Test fun `連結標題只問認得的網站`() {
        assertTrue(Words.site("https://docs.google.com/document/d/1").second); assertTrue(Words.site("https://www.youtube.com/watch?v=1").second)
        listOf("https://evil.example/x", "https://youtube.com.evil.example/", "https://youtube.com@evil.example/").forEach { assertFalse(it, Words.site(it).second); assertEquals("", runBlocking { Links.title(it) }) }
        assertEquals("報價單 & 合約", Links.parse("<title>x</title><meta property=\"og:title\" content=\"報價單 &amp; 合約\">")); assertEquals("報價單", Links.clean("報價單 - Google 文件", "Google 文件")); assertEquals("", Links.clean("登入 - Google 帳戶", "Google 文件"))
    }

    // ── 提醒 ──

    private fun posted() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
    private fun title(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    @Test fun `生日前一天和續保日，一天只提醒一次，點了到那個人`() {
        // App 一打開會補今天的提醒，等它跑完，不然會和這裡的假日期混在一起
        runBlocking { app.scope.coroutineContext.job.children.toList().forEach { withTimeoutOrNull(3_000) { it.join() } } }
        val today = LocalDate.of(2026, 12, 20)
        val ps = listOf(person("甲", birthday = "1990-12-21"), person("乙", birthday = "1990-12-22"), person("丙").with(Field("續保日", "date", "2027-01-15"), Field("別的", "date", "2026-12-21")), person("丁").with(Field("續保日", "date", "2027-03-01")))
        val s = AppSettings(birthdayNotice = true, dueFields = setOf("續保日"), dueDays = 30); assertEquals(listOf("chat/p-甲", "profile/p-丙"), Alerts.due(ps, s, today).map { it.page })
        app.settings.update { it.copy(birthdayNotice = true, dueFields = setOf("續保日")) }
        runBlocking { dao.upsertPeople(ps); assertEquals(2, app.alerts.daily(today)); assertEquals(0, app.alerts.daily(today.plusDays(1)) - 1 /* 隔天只多了乙的生日 */) }
        val n = posted().first { "甲" in title(it) }; assertEquals("chat/p-甲", shadowOf(n.contentIntent).savedIntent.getStringExtra("page"))
    }
    @Test fun `來電認人`() {
        val ps = listOf(person("林大福", phone = "0912-000-001 / 02-2345-6789"), person("陳小明"))
        assertEquals("林大福", Alerts.caller(listOf("02 2345 6789", "來電"), null, ps, emptyList())?.name); assertEquals("陳小明", Alerts.caller(listOf("陳小明", "LINE語音通話來電中"), Platform.LINE, ps, emptyList())?.name); assertNull(Alerts.caller(listOf("0900000999"), null, ps, emptyList()))
        assertTrue(Alerts.incoming(listOf("0912", "來電"), 0)); assertFalse(Alerts.incoming(listOf("未接來電"), 0)); assertFalse(Alerts.incoming(listOf("通話中"), 0)); assertTrue(Alerts.incoming(listOf("x"), 1)); assertFalse(Alerts.incoming(listOf("來電"), 2))
    }
    @Test fun `安靜時段：自己開自己關，使用者開的不動`() {
        val on = NotificationListenerService.INTERRUPTION_FILTER_PRIORITY; val off = NotificationListenerService.INTERRUPTION_FILTER_ALL
        val phone = object : Quiet.Phone { override var filter = off }; app.settings.update { it.copy(shift = "小夜", shifts = listOf(Shift("小夜", 60, 540))) }
        val d = LocalDate.of(2026, 12, 20); fun go(h: Int) = app.quiet.check(d.atTime(h, 0), phone)
        go(0); assertEquals(off, phone.filter); go(2); assertEquals(on, phone.filter); go(9); assertEquals(off, phone.filter)
        go(2); phone.filter = off; go(3); assertEquals("使用者自己關掉就不再開", off, phone.filter); go(10)
        phone.filter = on; go(2); go(10); assertEquals("本來就開著的，時間到不關", on, phone.filter)
        assertTrue(Shift("大夜", 22 * 60, 6 * 60).let { it.has(23 * 60) && it.has(60) && !it.has(7 * 60) })
        app.settings.update { it.copy(shift = "") }; phone.filter = off; go(2); assertEquals(off, phone.filter)
    }
    @Test fun `安靜時段裡只有重要聯絡人會響`() {
        val now = System.currentTimeMillis(); app.settings.update { it.copy(shift = "全天", shifts = listOf(Shift("全天", 0, 1439))) }; if (LocalTime.now().let { it.hour == 23 && it.minute == 59 }) return
        runBlocking {
            dao.upsertPeople(listOf(person("護理長"), person("同事"))); app.marks.update("p-護理長") { it.copy(vip = true) }
            app.recorder.record(LINE, styled(app, listOf(Triple("同事", "在嗎", now)), shortcut = "a"), now); app.recorder.record(LINE, styled(app, listOf(Triple("護理長", "可以來支援嗎", now)), shortcut = "b"), now)
        }
        assertEquals(listOf("⭐ 護理長"), posted().map(::title)); assertEquals("vip", posted().single().channelId)
    }
    @Test fun `兩個提醒同時跑，也只算一次`() = runBlocking {
        app.scope.coroutineContext.job.children.toList().forEach { withTimeoutOrNull(3_000) { it.join() } }
        dao.upsertPeople(listOf(person("甲", birthday = "1990-12-21"))); app.settings.update { it.copy(birthdayNotice = true) }
        assertEquals(1, List(8) { async(Dispatchers.IO) { app.alerts.daily(LocalDate.of(2026, 12, 20)) } }.awaitAll().sum())
    }
    @Test fun `接著放的檔案排在後面`() = runBlocking {
        app.recorder.record(LINE, plain(app, "陳小明", "素材給你", T0), T0); val r = dao.rooms().single().id
        repeat(5) { n -> app.recorder.attach(r, List(30) { app.media.take("$n".byteInputStream(), "第$n 批.txt")!! }, true) }
        assertEquals(dao.messages().filter { it.file.isNotEmpty() }.sortedBy { it.id }.map { it.fileName }, dao.messages().filter { it.file.isNotEmpty() }.sortedWith(compareBy({ it.at }, { it.id })).map { it.fileName })
    }
    @Test fun `未接來電寫進聊天室，不會算成同一則`() = runBlocking {
        app.recorder.record(LINE, plain(app, "陳小明", "未接來電", T0), T0); app.recorder.record(LINE, plain(app, "陳小明", "未接來電", T0 + 3_600_000), T0 + 3_600_000)
        assertEquals(2, dao.messages().count { it.kind == Message.KIND_CALL }); assertEquals(1, dao.rooms().size)
    }
    @Test fun `重複的人合併：空的補上，聊天室和家長都移過來`() = FakeWorkspace().use { w ->
        SecretBox.setToken(app, "ntn_good_token"); app.sync.base = w.base; app.editor.settle = 1; app.settings.update { it.copy(setupDone = true, notionDb = FakeWorkspace.DB) }
        w.page(8, "林大福", "Phone" to "0912-000-001"); w.page(9, "林大福", "Phone" to "0912-000-001", "綽號" to "福哥")
        runBlocking {
            app.sync.run(); val now = System.currentTimeMillis(); app.recorder.record("com.discord", styled(app, listOf(Triple("fu", "嗨", now)), shortcut = "d"), now); app.recorder.assign(dao.rooms().single().id, id(w,9))
            app.marks.update(id(w,9)) { it.copy(warn = "棄單 1 次") }; app.marks.update(id(w,1)) { it.copy(kin = listOf(Kin(id(w,9), "爸爸"))) }
            assertEquals(listOf("綽號"), app.editor.missing(id(w,8), id(w,9))); app.editor.merge(id(w,8), id(w,9))
            assertTrue(w.pages[w.pid(9)]!!.trashed); assertFalse(w.pages[w.pid(8)]!!.trashed)
            assertEquals("福哥", dao.person(id(w,8))!!.nick)
            assertEquals(id(w,8), dao.rooms().single().personId)
            assertEquals("棄單 1 次", app.marks.of(id(w,8)).warn); assertEquals(id(w,8), app.marks.of(id(w,1)).kin.single().id)
        }
    }
}
