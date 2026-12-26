package com.kamaje122.kmpeople

import com.kamaje122.kmpeople.core.Attempt
import com.kamaje122.kmpeople.core.ChangedElsewhere
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.core.Values
import com.kamaje122.kmpeople.notion.NotionException
import com.kamaje122.kmpeople.notion.NotionFields
import com.kamaje122.kmpeople.notion.NotionParser
import com.kamaje122.kmpeople.notion.Prop
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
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
import java.util.TimeZone

/** 寫回 Notion：最怕的是弄丟資料、變成兩個人、蓋掉別人改的。 */
@RunWith(RobolectricTestRunner::class)
class EditorTest {
    private lateinit var w: FakeWorkspace
    private val dao get() = app.db.dao(); private val ed get() = app.editor
    private fun id(n: Int) = NotionParser.id(w.pid(n))

    @Before fun up() {
        fakeKeystore(); SecretBox.setToken(app, "ntn_good_token"); w = FakeWorkspace(); app.sync.base = w.base; ed.settle = 1
        app.settings.update { it.copy(setupDone = true, notionDb = FakeWorkspace.DB, notionDbName = "人脈存摺") }; runBlocking { app.sync.run() }; w.log.clear()
    }
    @After fun down() { w.close(); shutdown(app.scope) }

    private suspend fun edit(n: Int, after: Values) { val s = ed.open(id(n)); w.log.clear(); ed.save(id(n), s.props, s.now, after) }
    private suspend fun error(f: suspend () -> Unit): NotionException = try { f(); throw AssertionError("應該要失敗") } catch (e: NotionException) { e }

    @Test fun `只送改過的那一格，手機馬上跟著變`() = runBlocking {
        dao.upsertPeople(listOf(dao.person(id(1))!!.copy(pinned = true, icon = "🐶")))
        edit(1, mapOf("Phone" to listOf(" 0911-111-111 ")))
        assertEquals(1, w.writes().size); assertEquals("""{"properties":{"Phone":{"phone_number":"0911-111-111"}}}""", w.writes().single().second.toString())
        val p = dao.person(id(1))!!; assertEquals("0911-111-111", p.phone); assertTrue(p.pinned); assertEquals("🐶", p.icon); assertEquals("阿明", p.nick)
    }

    @Test fun `每一種欄位都寫得進去，也清得掉`() = runBlocking {
        val v = mapOf(
            "名稱" to listOf("陳大明"), "綽號" to listOf("第一行\n第二行 😂"), "Phone" to listOf("0911"), "LINE" to listOf("ming-line"), "Email" to listOf("ming@example.com"), "出生年月日" to listOf("民國84年3月6日"),
            "公司" to listOf("晴天咖啡", "新公司"), "燈號" to listOf("🟡"), "會員狀況" to listOf("老朋友"), "推薦次數" to listOf("1,234.5"), "月收入" to listOf("６００００"), "身分證字號" to listOf("B200000002"), "吃素" to listOf(NotionFields.ON),
            "家人" to listOf(id(3)), "代表人" to listOf(id(2)), "公司資料" to listOf("co-1"), "負責人" to listOf("u-1"),
        )
        edit(1, v)
        assertEquals("陳大明", dao.person(id(1))!!.name); assertEquals("1995-03-06", dao.person(id(1))!!.birthday); assertEquals("ming@example.com", dao.person(id(1))!!.email)
        assertEquals(60000, w.prop(1, "月收入").getInt("number")); assertEquals(1234.5, w.prop(1, "推薦次數").getDouble("number"), 0.0)
        val now = ed.open(id(1)); assertEquals(listOf("第一行\n第二行 😂"), now.now["綽號"]); assertEquals(listOf("晴天咖啡", "新公司"), now.now["公司"]); assertEquals(listOf(NotionFields.ON), now.now["吃素"]); assertEquals(listOf(id(3)), now.now["家人"])
        assertTrue("新選項要出現在清單", "新公司" in now.props.first { it.name == "公司" }.options)
        // 身分證字號還是只存加密的
        val p = dao.person(id(1))!!; assertFalse("B200000002" in p.toString()); assertTrue("B200000002" in SecretBox.open(p.secrets))
        edit(1, v.keys.filter { it != "名稱" && it != "會員狀況" }.associateWith { emptyList() })
        val empty = ed.open(id(1)).now; assertEquals(setOf("名稱", "會員狀況"), empty.filterValues { it.isNotEmpty() }.keys); assertEquals("", dao.person(id(1))!!.phone)
    }

    @Test fun `超過 25 個關聯也一個都不會少`() = runBlocking {
        w.prop(1, "家人").put("relation", w.ids(*(2..180).toList().toIntArray()))
        val s = ed.open(id(1)); assertEquals(179, s.now["家人"]!!.size)
        ed.save(id(1), s.props, s.now, mapOf("家人" to s.now["家人"]!! + id(500)))
        assertEquals(180, w.prop(1, "家人").getJSONArray("relation").length())
    }

    @Test fun `很長的文字會切段，表情符號不會壞掉`() = runBlocking {
        val long = "好".repeat(1999) + "😂" + "字".repeat(3000); edit(1, mapOf("地址" to listOf(long)))
        assertEquals(3, w.prop(1, "地址").getJSONArray("rich_text").length()); assertEquals(listOf(long), ed.open(id(1)).now["地址"])
    }

    @Test fun `打開之後 Notion 上同一格被改過，要先問`() = runBlocking {
        val s = ed.open(id(1)); w.prop(1, "Phone").put("phone_number", "0999"); w.prop(1, "綽號").put("rich_text", JSONArray()); w.log.clear()
        try { ed.save(id(1), s.props, s.now, mapOf("Phone" to listOf("0911"))); fail() } catch (e: ChangedElsewhere) { assertEquals(mapOf("Phone" to listOf("0999")), e.now) }
        assertTrue(w.writes().isEmpty())
        // 使用者決定用自己的
        ed.save(id(1), s.props, s.now + mapOf("Phone" to listOf("0999")), mapOf("Phone" to listOf("0911"))); assertEquals("0911", w.prop(1, "Phone").getString("phone_number"))
        // 別的格子被改、或剛好改成一樣，都不用問
        val t = ed.open(id(1)); w.prop(1, "Phone").put("phone_number", "0922"); ed.save(id(1), t.props, t.now, mapOf("Phone" to listOf("0922"), "Email" to listOf("a@example.com")))
    }

    @Test fun `欄位被改名、人被刪掉，都不會亂寫`() = runBlocking {
        val s = ed.open(id(1)); w.pages.getValue(w.pid(1)).props.remove("Phone"); assertTrue("Phone" in error { ed.save(id(1), s.props, s.now, mapOf("Phone" to listOf("1"))) }.message!!)
        w.pages.getValue(w.pid(2)).trashed = true; assertTrue("刪掉" in error { ed.open(id(2)) }.message!!); assertTrue(w.writes().isEmpty())
    }

    @Test fun `新增一個人`() = runBlocking {
        val s = ed.open(""); assertTrue(s.now.isEmpty())
        val who = ed.create(s.props, mapOf("名稱" to listOf("周子涵"), "Phone" to listOf("0933"), "公司" to emptyList()), null) {}
        val body = w.writes().single().second; assertEquals(FakeWorkspace.DB, body.getJSONObject("parent").getString("data_source_id")); assertEquals(setOf("名稱", "Phone"), body.getJSONObject("properties").keys().asSequence().toSet())
        assertEquals("周子涵" to "0933", dao.person(who)!!.let { it.name to it.phone })
        assertTrue("名稱" in error { ed.create(s.props, mapOf("名稱" to listOf("  ")), null) {} }.message!!)
    }

    @Test fun `新增時斷線，不會變成兩個人`() = runBlocking {
        val s = ed.open(""); val v = mapOf("名稱" to listOf("周子涵"), "Phone" to listOf("0933")); fun count() = w.pages.values.count { w.nameOf(it) == "周子涵" }
        // 本來就有一位同名的
        w.page(50, "周子涵")
        // Notion 收到了，只是沒回覆
        w.dropAfter = "POST /v1/pages"; val a = ed.create(s.props, v, null) {}; assertEquals(2, count()); assertFalse(a == id(50)); assertEquals("0933", dao.person(a)!!.phone)
        // Notion 根本沒收到：自己再送一次
        w.dropBefore = "POST /v1/pages"; ed.create(s.props, v, null) {}; assertEquals(3, count())
        // 收到了，但接著連確認都連不上；之後改了電話再按一次
        var note: Attempt? = null; w.dropAfter = "POST /v1/pages"; w.before = { if (it.endsWith("/query") && w.writes().last().first == "POST /v1/pages" && count() == 4) w.dropBefore = "POST /v1/data_sources" }
        assertTrue("不會變成兩個人" in error { ed.create(s.props, v, null) { note = it } }.message!!); assertEquals(4, count())
        w.before = {}; w.dropBefore = ""; val c = ed.create(s.props, v + ("Phone" to listOf("0944")), note) {}; assertEquals(4, count()); assertEquals("0944", dao.person(c)!!.phone)
    }

    @Test fun `忙碌時新增不會自己重送，修改會`() = runBlocking {
        val s = ed.open(""); w.log.clear()
        w.before = { if (it == "POST /v1/pages" && w.writes().size == 1) w.fail.add(503) }
        ed.create(s.props, mapOf("名稱" to listOf("新朋友一號")), null) {}; assertEquals(1, w.pages.values.count { w.nameOf(it) == "新朋友一號" })
        w.before = { if (it.startsWith("PATCH") && w.writes().count { x -> x.first.startsWith("PATCH") } == 1) w.fail.add(503) }
        edit(1, mapOf("Phone" to listOf("0955"))); assertEquals("0955", w.prop(1, "Phone").getString("phone_number"))
    }

    @Test fun `新增欄位，九種都可以，馬上能填`() = runBlocking {
        for ((type, label) in NotionFields.NEW_TYPES) { val l = ed.addField("  新的 $label ", type); assertEquals(type, l.first { it.name == "新的 $label" }.type) }
        val name = "新的 " + NotionFields.NEW_TYPES.first { it.first == "select" }.second
        edit(1, mapOf(name to listOf("A 型"))); assertTrue(dao.person(id(1))!!.fields.contains("A 型"))
    }

    @Test fun `撞到舊欄位的名稱或代號，一定擋下來`() = runBlocking {
        for (n in listOf("Phone", "phone", " Phone ", "title", ":3", "%3A3")) { error { ed.addField(n, "number") } }
        error { ed.addField("  ", "number") }
        assertTrue(w.writes().isEmpty()); assertEquals("phone_number", w.schema.getValue("Phone").getString("type")); assertEquals("title", w.schema.getValue("名稱").getString("type"))
        // 做好了但沒回覆，也知道成功了
        w.dropAfter = "PATCH"; assertTrue(ed.addField("血型", "select").any { it.name == "血型" })
    }

    @Test fun `沒開權限時，說得出要打開哪一個`() = runBlocking {
        val s = ed.open(id(1)); w.powers = setOf("read")
        error { ed.save(id(1), s.props, s.now, mapOf("Phone" to listOf("1"))) }.let { assertTrue(it.noAccess); assertTrue("更新內容" in it.message!!) }
        error { ed.create(s.props, mapOf("名稱" to listOf("甲")), null) {} }.let { assertTrue(it.noAccess); assertTrue("新增內容" in it.message!!) }
        error { ed.addField("血型", "select") }.let { assertTrue(it.noAccess) }; error { app.sync.api().users() }.let { assertTrue("使用者資訊" in it.message!!) }
        w.powers = setOf("read", "insert"); w.full = true; error { ed.create(s.props, mapOf("名稱" to listOf("甲")), null) {} }.let { assertFalse(it.noAccess); assertTrue("空間滿了" in it.message!!) }
    }

    @Test fun `讀到一半時存的資料，不會被舊的蓋回去`() = runBlocking {
        // 讀取通訊錄的回覆是舊的：在它送出之後才存檔
        val rows = app.sync.api().rows(FakeWorkspace.DB); edit(1, mapOf("Phone" to listOf("0966"))); val s = ed.open("")
        val new = ed.create(s.props, mapOf("名稱" to listOf("剛新增的人")), null) {}
        FakeNotion(rows).use { app.sync.base = it.base; app.sync.run() }
        assertEquals("0966", dao.person(id(1))!!.phone); assertFalse(dao.person(new)!!.gone); assertFalse(dao.person(id(2))!!.gone)
    }

    @Test fun `在別的資料庫裡找得到`() = runBlocking {
        assertEquals(listOf("co-1".replace("-", "") to "好日子設計有限公司"), app.sync.api().find("ds-co", "好日子")); assertEquals(emptyList<Any>(), app.sync.api().find("ds-co", "沒有"))
        assertTrue("還沒分享" in error { app.sync.api().find("ds-x", "") }.message!!); assertEquals(listOf("u-1" to "小編"), app.sync.api().users())
    }

    @Test fun `日期和數字看得懂各種寫法`() {
        val zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Asia/Taipei"))
        try {
            val d = Prop("x", "日", "date"); fun t(s: String) = NotionFields.clean(d, listOf(s)).single()
            for (s in listOf("1995/3/5", "1995-03-05", "1995.3.5", "19950305", "民國84年3月5日", "１９９５／３／５", "1995年3月5日")) { assertEquals(s, "1995-03-05", t(s)); assertEquals("", NotionFields.problem(d, listOf(s))) }
            assertEquals("2026-12-26 09:00 ～ 2026-12-27 18:30", t("2026/12/26 9:00 ~ 2026/12/27 18:30"))
            for (s in listOf("84/3/5", "2026/2/30", "明天", "2026/1/1 ～", "2026/1/1 25:00", "2026/1/1 9:00 ～ 2026/1/2", "2026/1/2 ～ 2026/1/1")) assertTrue(s, NotionFields.problem(d, listOf(s)).isNotEmpty())
            assertEquals("""{"date":{"start":"2026-12-26T09:00:00+08:00","end":null}}""", NotionFields.write(d, listOf("2026/12/26 9:00")).toString())
            fun read(s: String) = NotionFields.read(JSONObject("""{"type":"date","date":{"start":"$s","end":null,"time_zone":null}}""")).single()
            assertEquals("2026-12-26 09:00", read("2026-12-26T09:00:00.000+08:00")); assertEquals("2026-12-26 09:00", read("2026-12-26T01:00:00.000Z")); assertEquals("2026-12-26 09:00", read("2026-12-26T09:00:00.000"))
            val n = Prop("x", "數", "number"); assertEquals(listOf("52000"), NotionFields.clean(n, listOf("52,000"))); assertEquals(listOf("0.5"), NotionFields.clean(n, listOf("0.50"))); assertEquals("""{"number":-3}""", NotionFields.write(n, listOf("-3")).toString())
            for (s in listOf("五萬", "1.2.3", "-")) assertTrue(NotionFields.problem(n, listOf(s)).isNotEmpty()); assertEquals("""{"number":null}""", NotionFields.write(n, emptyList()).toString())
            assertEquals("甲，乙", NotionFields.optionName(" 甲,乙 ")); assertNull(NotionFields.parseDate(""))
        } finally { TimeZone.setDefault(zone) }
    }

    @Test fun `有粗體或連結的格子認得出來`() {
        fun s(x: String) = NotionFields.styled(JSONObject("""{"type":"rich_text","rich_text":[$x]}"""))
        assertFalse(s("""{"type":"text","plain_text":"a","href":null,"annotations":{"bold":false,"color":"default"}}""")); assertTrue(s("""{"type":"text","plain_text":"a","href":null,"annotations":{"bold":true,"color":"default"}}"""))
        assertTrue(s("""{"type":"mention","plain_text":"@a"}""")); assertTrue(s("""{"type":"text","plain_text":"a","href":"https://example.com"}"""))
    }
}
