package com.kamaje122.kmpeople

import com.kamaje122.kmpeople.core.Beeper
import com.kamaje122.kmpeople.core.LineExport
import com.kamaje122.kmpeople.core.Matcher
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.data.Backup
import com.kamaje122.kmpeople.data.ChatRoom
import com.kamaje122.kmpeople.data.Message
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.notion.Field
import com.kamaje122.kmpeople.notion.NotionParser
import com.kamaje122.kmpeople.ui.ChatThread
import com.kamaje122.kmpeople.ui.HomeState
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.screens.matches
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.LocalDate

/** 各行各業每天會遇到的情況。人名、電話、對話全部虛構。 */
@RunWith(RobolectricTestRunner::class)
class PersonaTest {
    private val LINE = "jp.naver.line.android"; private val WA = "com.whatsapp"; private val SMS = "com.google.android.apps.messaging"; private val IG = "com.instagram.android"; private val DC = "com.discord"; private val FB = "com.facebook.orca"
    private val dao get() = app.db.dao(); private val rec get() = app.recorder
    private var job = ""; private val bad = ArrayList<String>(); private var t = T0

    @Before fun up() { fakeKeystore(); ReplyHub.clear() }
    @After fun down() { shutdown(app.scope); assertTrue(bad.joinToString("\n"), bad.isEmpty()) }

    /** 記下每一項，全部跑完才一起說哪裡不對 */
    private fun check(what: String, want: Any?, got: Any?) {
        val ok = want == got; if (!ok) bad += "$job｜$what｜應該 $want，實際 $got"
        System.getenv("KM_REPORT")?.let { File(it).appendText(JSONObject().put("job", job).put("what", what).put("want", "$want").put("got", "$got").put("ok", ok).toString() + "\n") }
    }
    private fun work(who: String, f: suspend () -> Unit) { job = who; runBlocking { f() } }
    private suspend fun people(vararg p: Person) = dao.upsertPeople(p.toList())
    private suspend fun simple(pkg: String, title: String, text: String): Int { t += 60_000; return rec.record(pkg, plain(app, title, text, t), t) }
    private suspend fun chat(pkg: String, who: String, text: String, group: String? = null, key: String = group ?: who): Int { t += 200_000; return rec.record(pkg, styled(app, listOf(Triple(who, text, t)), group, key), t) }
    private suspend fun room(name: String) = dao.rooms().singleOrNull { it.name == name }
    private suspend fun of(name: String) = dao.rooms().filter { it.personId == "p-$name" }
    private fun Person.with(vararg f: Field) = copy(fields = NotionParser.toJson(f.toList()))
    private fun notion(vararg v: Pair<String, JSONObject>) = NotionParser.people(listOf(row("00000000-0000-0000-0000-000000000001", "甲").also { o -> v.forEach { (k, x) -> o.getJSONObject("properties").put(k, x) } })) { it }.single()
    private fun tel(s: String?) = JSONObject().put("id", "x").put("type", "phone_number").put("phone_number", s ?: JSONObject.NULL)

    @Test fun `高中老師`() = work("高中老師") {
        people(person("王小明"), person("李雅婷"))
        chat(LINE, "王小明媽媽", "老師您好，小明今天請假"); val r = room("王小明媽媽")!!
        check("家長「王小明媽媽」不會被當成學生本人", null, r.personId); check("會建議可能和王小明有關", "p-王小明", Matcher.match(Platform.LINE, r.name, r.name, dao.people()).suggestions.firstOrNull())
        chat(LINE, "陳媽媽", "請問校外教學幾點集合", "高一甲班親會"); check("班親會自己一間", true, room("高一甲班親會")?.isGroup)
        chat(LINE, "王小明", "收到", "王小明小組報告"); check("學生在小組說的話，不會跑進他的私人聊天室", 0, of("王小明").size)
        t += 60_000; val n = androidx.core.app.NotificationCompat.MessagingStyle(androidx.core.app.Person.Builder().setName("我").build()).setConversationTitle("李雅婷生日驚喜團").addMessage("別讓雅婷知道", t, androidx.core.app.Person.Builder().setName("李雅婷").build())
        rec.record(DC, androidx.core.app.NotificationCompat.Builder(app, "messages").setSmallIcon(1).setStyle(n).setShortcutId("g9").build(), t)
        check("群組名稱含有人名、平台又沒標明是群組時，也不會混進私訊", 0, of("李雅婷").size)
    }
    @Test fun `房仲`() = work("房仲") {
        val p = person("林大福", phone = "0912-000-001 / 02-2345-6789"); people(p)
        chat(SMS, "02-2345-6789", "房子還在嗎"); check("一格填兩支電話，市話傳來也認得", 1, of("林大福").size)
        shadowOf(app).clearNextStartedActivities(); Phone.dial(app, p.phone); check("按打電話，只帶出第一支號碼", "0912-000-001", shadowOf(app).nextStartedActivity.data!!.schemeSpecificPart)
        check("用號碼中間幾碼找得到客戶", true, p.matches("2345"))
    }
    @Test fun `保險業務`() = work("保險業務") {
        val p = notion("Phone" to tel(null), "緊急聯絡人電話" to tel("0933-000-003")); check("本人沒填電話時，不會把緊急聯絡人當成本人的電話", "", p.phone)
        people(p); chat(SMS, "0933000003", "我是他太太"); check("緊急聯絡人傳簡訊，不會算成客戶本人", null, room("0933000003")?.personId)
        check("生日當天會說今天", 0 to 36, When.birthday("1990-05-01", LocalDate.of(2026, 5, 1))); check("閏年 2/29 生日，平年也會提醒", 28, LocalDate.of(2026, 2, 1).plusDays(When.birthday("2000-02-29", LocalDate.of(2026, 2, 1))!!.first.toLong()).dayOfMonth)
        check("年底會跨年算生日", 5, When.birthday("1990-01-02", LocalDate.of(2026, 12, 28))!!.first)
    }
    @Test fun `餐廳老闆`() = work("餐廳老闆") {
        check("「3個人要來吃飯」會記下來", 1, simple(LINE, "陳先生", "3個人要來吃飯")); check("「5 個便當外帶」會記下來", 1, simple(LINE, "陳先生", "5 個便當外帶")); check("「2條魚多少錢」會記下來", 1, simple(LINE, "陳先生", "2條魚多少錢"))
        check("「3 則新訊息」不是內容，不記", 0, simple(LINE, "陳先生", "3 則新訊息")); check("「5 new messages」不記", 0, simple(LINE, "陳先生", "5 new messages"))
        check("訂位簡訊會記下來", 1, chat(SMS, "0912000005", "12/31 晚上 6 點 8 位，姓陳")); check("客人用三個平台訂位，三間都在", 1, chat(IG, "chen.example", "還有位子嗎"))
    }
    @Test fun `美髮設計師`() = work("美髮設計師") {
        people(person("張小美"), person("林小美")); chat(LINE, "小美", "想染髮"); check("兩個小美，不會亂猜", null, room("小美")!!.personId); check("兩個都列出來讓人選", 2, Matcher.match(Platform.LINE, "小美", "小美", dao.people()).suggestions.size)
        rec.assign(room("小美")!!.id, "p-林小美"); chat(LINE, "小美", "改下午可以嗎"); check("選過一次，之後都直接進去", 2, dao.messagesOf(room("小美")!!.id).size)
        chat(IG, "mei.hair", "看到你的作品"); rec.assign(room("mei.hair")!!.id, "p-林小美"); check("IG 併進同一個人", 2, of("林小美").size)
    }
    @Test fun `護理師`() = work("護理師") {
        check("「視訊通話可以嗎」是聊天，會記下來", 1, chat(LINE, "學姊", "視訊通話可以嗎")); check("「語音通話比較快」會記下來", 1, chat(LINE, "學姊", "語音通話比較快")); check("「未接來電」記一筆", 1, chat(LINE, "學姊", "未接來電")); check("「LINE通話來電中…」不記", 0, chat(LINE, "學姊", "LINE通話來電中…"))
        chat(LINE, "阿芳", "明天跟你換班", "內科 8 樓"); chat(LINE, "阿芳", "拜託", "內科 8 樓"); check("換班群組照順序記", listOf("明天跟你換班", "拜託"), dao.messagesOf(room("內科 8 樓")!!.id).sortedBy { it.at }.map { it.text })
    }
    @Test fun `診所櫃台`() = work("診所櫃台") {
        val many = (1..1_500).map { person("病患$it 號", phone = "09%08d".format(it)).with(Field("過敏", "rich_text", "無"), Field("Phone 2", "phone_number", "02%08d".format(it)), Field("備註", "rich_text", "x".repeat(80))) }; dao.upsertPeople(many)
        chat(SMS, "0900000777", "我想改時間"); check("1500 位病患，簡訊認得出是哪一位", "p-病患777 號", room("0900000777")!!.personId); chat(SMS, "0200000778", "改家裡電話"); check("第二支電話也認得", "p-病患778 號", room("0200000778")!!.personId)
        repeat(300) { i -> dao.upsertRoom(ChatRoom("r$i", "line", "路人 $i", firstAt = 1, lastAt = i.toLong())) }
        val s = System.nanoTime(); rec.rematch(); val ms = (System.nanoTime() - s) / 1_000_000; println("PERF rematch $ms"); check("300 間還不認識的聊天室重新認人，5 秒內做完", true, ms < 5_000)
        val q = System.nanoTime(); val hit = many.count { it.matches("0777") }; val qms = (System.nanoTime() - q) / 1_000_000; println("PERF search $qms"); check("1500 人搜尋電話，找得到", true, hit > 0)
        check("銀行驗證碼不留", 0, chat(SMS, "銀行", "驗證碼 123456 請勿告知他人"))
    }
    @Test fun `律師`() = work("律師") {
        people(person("趙先生甲")); repeat(3) { chat(LINE, "趙先生甲", "證據 $it") }; val pack = Backup.export(dao.rooms(), dao.messages(), "abc123456"); check("備份檔裡看不到對話內容", false, "證據" in pack)
        val back = Backup.import(pack, "abc123456"); check("還原後對話一則不少", 3, back.messages.size); check("還原後還記得是誰", "p-趙先生甲", back.rooms.single().personId); check("密碼錯打不開", true, runCatching { Backup.import(pack, "wrong999") }.isFailure)
        rec.detach(dao.rooms().single().id); rec.rematch(); check("說過不是他，就不會再配回去", 0, of("趙先生甲").size)
        app.settings.update { it.copy(keepDays = 30) }; check("設定 30 天，舊對話會清掉", 3, rec.prune(t + 40 * 86_400_000L)); app.settings.update { it.copy(keepDays = 0) }
    }
    @Test fun `計程車司機`() = work("計程車司機") {
        val p = person("機場周小姐", phone = "+886 912 000 009"); people(p); chat(SMS, "0912-000-009", "我到出口了"); check("+886 和 09 開頭是同一個人", 1, of("機場周小姐").size)
        shadowOf(app).clearNextStartedActivities(); Phone.map(app, "桃園機場 第二航廈"); check("地址打得開地圖", "geo", shadowOf(app).nextStartedActivity.data!!.scheme); check("陌生號碼自己一間", 1, chat(SMS, "0988000111", "可以叫車嗎")); check("陌生號碼不會亂配", null, room("0988000111")!!.personId)
    }
    @Test fun `外送員`() = work("外送員") {
        check("客人說「來電鈴響就下樓」會記下來", 1, chat(LINE, "客人", "來電鈴響就下樓")); check("連續兩句一樣的「到了」都記", 2, chat(SMS, "0912000020", "到了") + chat(SMS, "0912000020", "到了"))
        val r = room("0912000020")!!; check("兩則未讀", 2, r.unread); rec.read(listOf(r.id)); check("看過就沒有紅點", 0, room("0912000020")!!.unread)
        rec.record(SMS, styled(app, listOf(Triple("0912000021", "在哪", t)), null, "x21", reply = true), t); check("收到後可以直接回", true, room("0912000021")!!.id in ReplyHub.live.value)
    }
    @Test fun `水電師傅`() = work("水電師傅") {
        people(person("建設公司陳經理", phone = "02-2345-6789 分機 12"), person("吳太太", phone = "(02) 8765-4321")); chat(SMS, "0287654321", "水管漏水"); check("括號寫法的市話認得", 1, of("吳太太").size)
        chat(SMS, "0223456789", "明天來估價"); check("有寫分機的市話也認得", 1, of("建設公司陳經理").size); check("電話格照原樣保留", "02-2345-6789 分機 12", dao.person("p-建設公司陳經理")!!.phone)
    }
    @Test fun `影片剪輯師`() = work("影片剪輯師") {
        people(person("導演阿凱")); chat(LINE, "導演阿凱", "素材給你"); val r = of("導演阿凱").single().id; val a = app.media.take(give("a", png(0xFFFF0000.toInt())))!!; check("一次放 30 個檔案", 30, rec.attach(r, List(30) { a }, true)); check("一樣的檔案只存一份", 1, File(app.filesDir, "media").listFiles()!!.size)
        val v = app.media.take(give("v", ByteArray(2_000_000) { 5 }), "video/mp4")!!; rec.attach(r, listOf(v), false); check("影片標成影片", "[影片]", dao.rooms().single().lastText); rec.deleteRoom(r); check("刪聊天室，檔案一起清掉", 0, File(app.filesDir, "media").listFiles()!!.size)
    }
    @Test fun `網拍賣家`() = work("網拍賣家") {
        app.sync.run { }; com.kamaje122.kmpeople.core.SecretBox.setToken(app, "ntn_good_token")
        FakeWorkspace().use { w ->
            app.sync.base = w.base; app.editor.settle = 1; app.settings.update { it.copy(notionDb = FakeWorkspace.DB) }; app.sync.run(); val id = NotionParser.id(w.pid(1)); val a = "https://www.facebook.com/profile.php?id=1001"; val b = "https://www.facebook.com/profile.php?id=1002"
            app.editor.saveAccount(id, Platform.FB, "", a); check("同一個客人可以加第二個 FB 數字網址", "可以", runCatching { app.editor.saveAccount(id, Platform.FB, "", b, extra = true); "可以" }.getOrElse { it.message })
            check("兩個 FB 都在", listOf(a, b), dao.person(id)!!.own(Platform.FB)); check("個人資料看得出是哪一個 FB", true, "1001" in Matcher.account(a))
        }
        // 客服常常兩分鐘內對同一人回兩次「好的」
        fun reply(at: Long, n: Int) = styled(app, listOf<Triple<String?, String, Long>>(Triple("買家", "在嗎", T0)) + (0 until n).map { Triple(null, "好的", at + it * 60_000L) }, null, "buyer")
        rec.record(LINE, reply(T0 + 5_000, 1), T0 + 5_000); rec.record(LINE, reply(T0 + 5_000, 2), T0 + 70_000); check("一分鐘內回兩次「好的」，兩次都在", 2, dao.messagesOf(room("買家")!!.id).count { it.out })
    }
    @Test fun `軟體工程師`() = work("軟體工程師") {
        val code = "if (a_b > 50%) {\n  return \"\\n\";\n}"; chat(DC, "dev", code, "#backend"); check("程式碼的換行和符號都不變", code, dao.messages().single().text); check("搜尋 50% 不會變成萬用字元", 1, dao.search("50\\%").size)
        val long = "錯誤".repeat(6_000); chat(DC, "dev", long, "#backend"); check("一萬兩千字的紀錄不會被切掉", 12_000, dao.messages().maxOf { it.text.length })
        repeat(200) { t += 5_000; rec.record(DC, styled(app, listOf(Triple("bot", "build $it", t)), "#ci", "ci"), t) }; check("洗版 200 則一則不少", 200, dao.messagesOf(room("#ci")!!.id).size)
        check("關掉 Discord 就不記", 0, run { app.settings.update { it.copy(off = setOf("dc")) }; chat(DC, "dev", "hi").also { app.settings.update { it.copy(off = emptySet()) } } })
    }
    @Test fun `健身教練`() = work("健身教練") {
        people(person("Howard 陳志豪")); chat(LINE, "💪陳志豪💪", "今天練腿"); check("名字前後有表情符號也認得", 1, of("Howard 陳志豪").size); chat(IG, "howard", "教練早"); check("只有英文名時先建議，不亂配或請你確認", true, room("howard")!!.let { it.personId == null || it.autoLinked })
        chat(LINE, "💪陳志豪💪", "🔥🔥🔥"); check("只有表情符號的訊息也記", "🔥🔥🔥", dao.rooms().first { it.platform == "line" }.lastText)
    }
    @Test fun `導遊`() = work("導遊") {
        val p = person("Tanaka 田中太郎", phone = "+81 90-1234-5678"); people(p); chat(WA, "+81 90 1234 5678", "集合はどこ"); check("日本號碼認得", 1, of("Tanaka 田中太郎").size); check("日文訊息不變", "集合はどこ", dao.messages().single().text); check("WhatsApp 網址用國碼", "https://wa.me/819012345678", ReplyHub.webLink(Platform.WHATSAPP, p))
        chat(WA, "Anna", "OK", "京都五日團（20 個人）", "g"); check("群組名稱裡的人數不會被砍掉", true, room("京都五日團（20 個人）") != null)
    }
    @Test fun `花店老闆`() = work("花店老闆") {
        val a = person("甲客", birthday = "1990-01-03"); val b = person("乙客", birthday = "1980-12-30"); val today = LocalDate.of(2026, 12, 28); check("生日照遠近排", listOf("乙客", "甲客"), listOf(a, b).sortedBy { When.birthday(it.birthday, today)!!.first }.map { it.name }); check("沒填生日不會出錯", null, When.birthday("", today))
        val s = HomeState(listOf(a, b, person("結婚紀念日", child = true)), emptyList(), true); check("紀念日不會混進通訊錄", 2, s.contacts.size); check("訂單「玫瑰99朵」會記", 1, simple(LINE, "甲客", "玫瑰99朵，明天要")); check("訂單「99朵玫瑰」會記", 1, simple(LINE, "甲客", "99朵玫瑰"))
    }
    @Test fun `農夫`() = work("農夫") {
        check("「10個高麗菜」會記下來", 1, simple(LINE, "盤商阿土", "10個高麗菜")); check("「20箱」會記下來", 1, simple(LINE, "盤商阿土", "20箱")); check("全形數字「３個」會記", 1, simple(LINE, "盤商阿土", "３個"))
        val x = LineExport.parse("[LINE] 與盤商阿土的聊天記錄\n\n2025/03/01（六）\n上午05:10\t盤商阿土\t今天價格\n上午05:11\t我\t一斤 20"); rec.importLine(x, "我"); check("以前的 LINE 對話匯入同一間", 1, dao.rooms().size)
    }
    @Test fun `社工`() = work("社工") {
        val p = notion("身分證字號" to JSONObject().put("id", "s").put("type", "rich_text").put("rich_text", org.json.JSONArray().put(JSONObject().put("plain_text", "A100000001")))); check("身分證字號不會出現在一般欄位", false, "A100000001" in p.fields); people(p); check("搜尋不會洩漏身分證字號", false, p.matches("A100000001"))
        people(person("陳美玲", "x1"), person("陳美玲", "x2")); chat(LINE, "陳美玲", "我今天不舒服"); check("兩個同名個案，絕不自動配", null, room("陳美玲")!!.personId)
    }
    @Test fun `記者`() = work("記者") {
        chat(LINE, "消息來源", "明天有記者會"); chat(FB, "發言人", "明天十點"); check("一句話跨平台找得到", 2, dao.search("明天").size); check("貼文互動不算私訊", true, run { simple("com.facebook.katana", "Facebook", "王大同回應了你的貼文"); dao.messages().any { it.kind == Message.KIND_ACTIVITY } })
        chat(LINE, "消息來源", "我收回剛剛的話"); check("對方說收回，前一句仍在", 1, dao.search("記者會").size)
    }
    @Test fun `婚禮顧問`() = work("婚禮顧問") {
        people(person("新郎 林志偉"), person("新娘 許佳穎")); chat(LINE, "許佳穎", "捧花想要白色"); check("「新娘 許佳穎」認得出許佳穎", 1, of("新娘 許佳穎").size); chat(LINE, "許佳穎", "改粉色", "志偉❤️佳穎婚禮"); check("新人群組不混進私訊", 1, of("新娘 許佳穎").size)
        val a = room("許佳穎")!!; check("自動配對的會請你確認", true, a.autoLinked); rec.confirm(a.id); check("確認後不再問", false, room("許佳穎")!!.autoLinked)
    }
    @Test fun `里長`() = work("里長") {
        val l = (1..2_000).map { person("里民$it 號", tags = if (it % 2 == 0) "志工" else "住戶") }; dao.upsertPeople(l); check("2000 位里民都在", 2_000, HomeState(dao.people(), emptyList(), true).contacts.size); check("用關係篩志工", 1_000, l.count { "志工" in it.tagList }); check("用關係搜尋", true, l[1].matches("志工"))
        check("防災簡訊有記", 1, chat(SMS, "消防局", "颱風警報，請做好準備")); check("提醒大家小心驗證碼詐騙的簡訊會記", 1, chat(SMS, "里辦公處", "提醒：不要把驗證碼給別人，可撥 165 查證"))
    }
    @Test fun `寵物美容師`() = work("寵物美容師") {
        people(person("豆豆（王美華的柴犬）")); chat(LINE, "王美華", "豆豆可以洗澡嗎"); check("飼主傳來，至少會建議豆豆", true, room("王美華")!!.let { it.personId == null } && Matcher.match(Platform.LINE, "王美華", "王美華", dao.people()).suggestions.isNotEmpty())
        chat(LINE, "Lucky🐶媽咪", "營業嗎"); val r = room("Lucky🐶媽咪")!!; rec.assign(r.id, "p-豆豆（王美華的柴犬）"); chat(LINE, "Lucky🐶媽咪改名了", "在嗎", key = "Lucky🐶媽咪"); check("對方改暱稱，還是同一間", 1, dao.rooms().count { it.personId == "p-豆豆（王美華的柴犬）" })
    }
    @Test fun `會計師`() = work("會計師") {
        check("銀行扣款簡訊會記", 1, chat(SMS, "銀行", "您的帳戶於 12/28 扣款 1,200 元")); check("客戶問「密碼忘了」會記", 1, chat(LINE, "客戶甲", "報稅軟體密碼忘了，驗證碼收不到 2 次")); val d = app.media.take(give("d", ByteArray(900) { 9 }), "application/pdf")!!; val r = room("客戶甲")!!; rec.attach(r.id, listOf(d.copy(label = "十二月帳.pdf")), false); check("聊天列表看得到檔名", "[檔案] 十二月帳.pdf", room("客戶甲")!!.lastText)
        check("可以用檔名找到", 1, dao.search("十二月帳").size); rec.sent(r.id, "收到"); check("自己回的顯示在最後", true, room("客戶甲")!!.lastOut)
    }
    @Test fun `活動企劃`() = work("活動企劃") {
        val th = ChatThread("p-甲", person("甲", ig = "jia.main").with(Field("Instagram 2", "url", "jia.work")), listOf(ChatRoom("1", "ig", "jia.main", personId = "p-甲", lastAt = 1), ChatRoom("2", "ig", "jia.work", personId = "p-甲", lastAt = 2)))
        check("同一人兩個 IG，看得出回哪一個", listOf("IG・jia.work", "IG・jia.main"), th.chats.map(th::label)); check("40 間群組同時進來都在", 40, run { repeat(40) { chat(LINE, "同事", "進度 $it", "專案 $it") }; dao.rooms().count { it.isGroup } }); check("關掉群組就不記", 0, run { app.settings.update { it.copy(groups = false) }; chat(LINE, "同事", "x", "專案 1").also { app.settings.update { it.copy(groups = true) } } })
    }
    @Test fun `不用 Beeper 的人`() { job = "長輩"; check("沒裝 Beeper 也不會出錯", false, Beeper.installed(app)) }
}
