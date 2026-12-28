package com.kamaje122.kmpeople

import android.graphics.Bitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ActivityScenario
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.data.Kin
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Quick
import com.kamaje122.kmpeople.maps.GoogleMaps
import com.kamaje122.kmpeople.notion.Field
import com.kamaje122.kmpeople.notion.NotionParser
import com.kamaje122.kmpeople.ui.MainActivity
import com.kamaje122.kmpeople.ui.MainViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** 百工建議的 46 項：照真的操作走一遍。人名、電話、地址全部虛構。 */
@OptIn(ExperimentalTestApi::class)
abstract class ToolScreens {
    @get:Rule val ui = createEmptyComposeRule()
    protected lateinit var act: ActivityScenario<MainActivity>; protected lateinit var vm: MainViewModel
    protected val dao get() = app.db.dao(); protected val LINE = "jp.naver.line.android"; protected val now = System.currentTimeMillis() - 600_000; protected val h = 3_600_000L

    protected fun p(name: String, phone: String = "", tags: String = "", address: String = "", vararg f: Field) = person(name, phone = phone, tags = tags).copy(address = address, fields = NotionParser.toJson(f.toList()))

    @Before fun up() {
        // 畫面停不下來時早點說，不要等一分鐘
        Class.forName("androidx.test.espresso.IdlingPolicies").getMethod("setMasterPolicyTimeout", Long::class.java, java.util.concurrent.TimeUnit::class.java).invoke(null, 8L, java.util.concurrent.TimeUnit.SECONDS)
        fakeKeystore(); ReplyHub.clear(); SecretBox.setToken(app, "ntn_good_token"); app.sync.base = "http://127.0.0.1:1"; app.settings.update { it.copy(setupDone = true, notionDb = "ds-1", notionDbName = "人脈存摺", autoUpdate = false, linkTitles = false, replies = listOf(Quick("今天客滿了", ""), Quick("運費 60 元，滿千免運", "運費 寄送"))) }
        val day = LocalDate.now()
        runBlocking {
            dao.upsertPeople(listOf(
                p("王小明", "", "學生", "", Field("班級", "select", "高一甲")), p("李雅婷", "", "學生", "", Field("班級", "select", "高一乙")), p("王媽媽", "0912-000-001", "家長"), p("李爸爸", "0912-000-002", "家長"),
                p("林大福", "0912-000-003 / 02-2345-6789", "買方", "台北市中山區測試路 2 號", Field("過敏", "rich_text", "蝦子"), Field("續保日", "date", day.plusDays(9).toString())), p("張建國", "0912-000-004", "買方", "台北市大安區測試街 8 號"),
                p("陳太太", "0912-000-005", "賣方", "台北市中山區範例路 30 號"), p("林大福", "0912-000-003", "").copy(id = "p-twin"), p("少一碼", "0912-000-06"),
            ))
            app.marks.update("p-王小明") { it.copy(kin = listOf(Kin("p-王媽媽", "媽媽"))) }
            suspend fun say(who: String, text: String, at: Long, group: String? = null, key: String = group ?: who, reply: Boolean = false) = app.recorder.record(LINE, styled(app, listOf(Triple(who, text, at)), group, key, reply), at)
            say("王媽媽", "老師好，小明今天請假", now - 50 * h); say("王媽媽", "請問運費多少？週六下午三點 4 位，中山路 10 號 https://example.com/a", now - 30 * h, reply = true)
            say("王媽媽", "請問幾點集合", now - 5 * h, "高一甲班親會"); say("李爸爸", "收到", now - 4 * h, "高一甲班親會"); say("王媽媽", "謝謝老師", now - 3 * h, "高一甲班親會")
            say("陌生人甲", "你好我想買房", now - 2 * h); say("陌生人乙", "請問還有名額嗎", now - h); say("張建國", "晚點說", now - 26 * h)
        }
        ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").apply { isAccessible = true }.set(null, null)
        act = ActivityScenario.launch(MainActivity::class.java); act.onActivity { vm = ViewModelProvider(it)[MainViewModel::class.java] }
    }
    @After fun down() { act.moveToState(Lifecycle.State.DESTROYED); shutdown(app.scope, vm.viewModelScope) }

    protected fun shot(name: String) {
        repeat(4) { ui.waitForIdle(); Thread.sleep(40) }; val dir = System.getenv("KM_SHOTS") ?: return
        act.onActivity { a ->
            val v = a.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b)
            val g = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null); val f = g.javaClass.getDeclaredField("mViews").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST") (f.get(g) as List<android.view.View>).forEachIndexed { i, x -> if (i > 0) { c.drawColor(0x66000000); c.save(); c.translate((v.width - x.width) / 2f, (v.height - x.height) / 2f); x.draw(c); c.restore() } else x.draw(c) }
            File(dir).mkdirs(); File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    protected fun wait(why: String, ok: () -> Boolean) = try { ui.waitUntil(8_000) { ui.waitForIdle(); ok() } } catch (e: Throwable) { throw AssertionError("等不到：$why；畫面上有：" + runCatching { ui.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().flatMap { n -> n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.map { it.text } }.joinToString("｜").take(700) }.getOrDefault(""), e) }
    protected fun <T> androidx.compose.ui.semantics.SemanticsConfiguration.getOrElse(k: androidx.compose.ui.semantics.SemanticsPropertyKey<T>, d: () -> T): T = if (contains(k)) get(k) else d()
    protected fun count(t: String) = ui.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().size
    protected fun see(t: String) = wait(t) { count(t) > 0 }
    protected fun gone(t: String) = wait("「$t」消失") { count(t) == 0 }
    protected fun tap(t: String) { see(t); ui.onAllNodes(hasText(t, substring = true) and hasClickAction()).onFirst().performClick(); ui.waitForIdle() }
    protected fun scrollTap(t: String) { see(t); ui.onAllNodes(hasText(t, substring = true) and hasClickAction()).onFirst().performScrollTo().performClick(); ui.waitForIdle() }
    protected fun icon(d: String) { ui.onNodeWithContentDescription(d).performClick(); ui.waitForIdle() }
    protected fun back() { act.onActivity { it.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle() }
    protected fun open(page: String) { vm.open.value = page; ui.waitForIdle() }

    protected fun see(vararg any: String) = wait(any.joinToString("或")) { any.any { count(it) > 0 } }
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-xhdpi")
class ToolChatTest : ToolScreens() {
    @Test fun `列表：等我回、收起來、分類、存搜尋`() {
        see("王媽媽"); shot("t1-home"); tap("等我回"); see("張建國"); gone("高一甲班親會"); see("等了 1 天"); shot("t1b-wait"); tap("等我回")
        ui.onAllNodes(hasText("陌生人乙", substring = true) and hasClickAction()).onFirst().performTouchInput { swipeLeft() }; gone("陌生人乙"); scrollTap("收起來"); see("陌生人乙"); scrollTap("收起來")
        runBlocking { app.recorder.record(LINE, styled(app, listOf(Triple("陌生人乙", "還在嗎", now + 60_000)), shortcut = "陌生人乙"), now + 60_000) }; see("還在嗎")
        app.settings.update { it.copy(folders = listOf("專案 A")) }; open("folder/專案 A"); see("只看群組"); tap("高一甲班親會"); shot("t1c-folder"); wait("分類") { app.marks.state.value.values.any { it.folder == "專案 A" } }; back(); see("專案 A"); scrollTap("專案 A"); see("高一甲班親會"); gone("張建國"); shot("t1d-folder")
    }
    @Test fun `搜尋：條件、直接跳到那一句`() {
        icon("搜尋"); ui.onAllNodes(hasSetTextAction()).onFirst().performTextInput("from:王媽媽 請假"); see("小明今天請假"); shot("t2-search"); tap("小明今天請假"); see("這學期聯絡", "老師好"); shot("t2b-jump")
    }
    @Test fun `聊天室：標色、關鍵字回覆、常用、註記、交件日`() {
        open("chat/p-王媽媽"); see("老師好"); see("王小明的媽媽"); see("💡 運費 60 元"); see("唸出來"); shot("t3-chat")
        icon("常用回覆"); see("今天客滿了"); shot("t3b-quick"); tap("今天客滿了"); wait("填進去") { ui.onAllNodes(hasSetTextAction() and hasText("今天客滿了")).fetchSemanticsNodes().isNotEmpty() }
        app.marks.update("p-王媽媽") { it.copy(warn = "棄單 2 次", due = LocalDate.now().plusDays(2).toString(), dueWhat = "初稿") }; see("棄單 2 次"); see("2 天"); shot("t3c-strips")
        ui.onAllNodesWithText("運費多少", substring = true).onFirst().performTouchInput { longClick() }; see("加到行事曆"); shot("t3d-calendar"); tap("加到行事曆"); assertEquals(android.content.Intent.ACTION_INSERT, shadowOf(app).nextStartedActivity?.action ?: act.let { var a: String? = null; it.onActivity { x -> a = shadowOf(x).nextStartedActivity?.action }; a })
        icon("更多"); see("設成重要聯絡人"); shot("t3e-menu")
    }
    @Test fun `我到了：按一下直接送出`() { open("chat/p-王媽媽"); see("老師好"); scrollTap("我到了"); wait("送出") { runBlocking { dao.messages().any { it.out && it.text == "我到了" } } } }
    @Test fun `群組：只看某一位，家長寫稱呼`() {
        val r = runBlocking { dao.rooms().first { it.isGroup }.id }; open("chat/$r"); see("收到"); see("王小明的媽媽"); shot("t4-group")
        ui.onAllNodes(hasContentDescription("只看 王媽媽", substring = true) or androidx.compose.ui.test.SemanticsMatcher("只看") { n -> n.config.let { c -> val k = androidx.compose.ui.semantics.SemanticsActions.OnClick; k in c && c[k].label.orEmpty().startsWith("只看 王媽媽") } }).onFirst().performClick()
        see("看全部"); gone("收到"); shot("t4b-only"); tap("看全部"); see("收到")
    }
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-xhdpi")
class ToolPeopleTest : ToolScreens() {
    @Test fun `通訊錄：多條件、地址、班級分組、選電話`() {
        tap("通訊錄"); see("少一碼"); see("林大福（003）"); shot("t5-people"); tap("買方 2"); scrollTap("中山區"); see("符合的 1 人"); see("📍 中山區測試路 2 號"); shot("t5b-filter")
        ui.onAllNodes(hasContentDescription("打電話", substring = true)).onFirst().performClick(); see("02-2345-6789"); shot("t5c-phone"); tap("02-2345-6789"); gone("哪一支")
        app.settings.update { it.copy(groupBy = "班級") }; ui.onAllNodes(hasText("✕", substring = true)).onFirst().performScrollTo().performClick(); ui.onAllNodes(hasText("✕", substring = true)).onFirst().performScrollTo().performClick(); see("▶ 高一甲"); gone("王小明"); tap("高一甲"); see("王小明"); shot("t5d-class")
        icon("更多"); see("今天路線"); shot("t5e-menu")
    }
    @Test fun `名單很長：右邊快速索引`() {
        runBlocking { dao.upsertPeople("王李張陳林黃吳周徐孫".flatMap { c -> (1..4).map { p("${c}測$it") } }) }; tap("通訊錄"); wait("索引") { ui.onAllNodes(hasContentDescription("快速索引")).fetchSemanticsNodes().isNotEmpty() }; shot("t6-index")
        ui.onNodeWithContentDescription("快速索引").performTouchInput { down(center.copy(y = 4f)); moveTo(center.copy(y = height - 4f)) }; shot("t6b-drag"); ui.onNodeWithContentDescription("快速索引").performTouchInput { up() }
    }
    @Test fun `個人資料：家長、聯絡次數、忌口`() {
        open("profile/p-王小明"); see("👪 家長"); see("王媽媽"); shot("t7-kin"); scrollTap("加家長"); tap("爸爸"); see("的爸爸"); shot("t7b-pick"); tap("李爸爸"); wait("記住") { app.marks.of("p-王小明").kin.size == 2 }
        open("profile/p-王媽媽"); see("這學期聯絡", "全部 "); see("王小明的媽媽"); shot("t7c-parent"); open("profile/p-林大福"); see("蝦子"); shot("t7d-care")
    }
    @Test fun `是誰：連續處理`() { open("who"); see("還有 2 個"); shot("t9-who"); tap("先跳過"); see("還有 1 個"); tap("張建國"); see("都處理完了"); wait("歸給他") { runBlocking { dao.rooms().count { it.personId == "p-張建國" } == 2 } } }
    @Test fun `檢查資料`() { open("check"); see("重複的人：林大福"); shot("t10-check"); ui.onAllNodesWithText("留這一筆").onFirst().performClick(); see("只留這一筆"); shot("t10b-merge") }
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-xhdpi")
class ToolPagesTest : ToolScreens() {
    @Test fun `傳給多位：一個一個送`() {
        open("batch"); see("先勾要傳給誰"); scrollTap("家長全選"); tap("張建國"); ui.onAllNodes(hasSetTextAction()).onLast().performTextInput("明天停課一天"); see("一共 2 位"); shot("t8-batch"); tap("開始"); see("1／2"); shot("t8b-step")
        tap("跳過他"); see("2／2"); if (count("按一下直接送出") > 0) { tap("送出（"); see("都走完了") } else { scrollTap("複製並打開"); see("已經送出，下一位"); shot("t8c-paste"); tap("已經送出，下一位"); see("都走完了") }; see("送出 1 位"); shot("t8d-done")
    }
    @Test fun `今天路線：排順序看車程`() = FakeMaps().use { g ->
        GoogleMaps(app).apply { key = FakeMaps.KEY; from = "測試路 1 號" }; open("route"); see("張建國"); tap("張建國"); tap("陳太太"); see("排這 2 站"); shot("t11-pick"); tap("排這 2 站"); see("用 Google 地圖導航"); assertTrue(g.asked.isEmpty()); shot("t11b-order")
        tap("照這個順序"); see("46 分鐘"); assertEquals(2, g.asked.size); shot("t11c-times"); icon("張建國 往後"); gone("46 分鐘"); tap("幫我排最順"); see("46 分鐘"); assertEquals(5, g.asked.size)
    }
    @Test fun `檔案頁四格`() { open("files/p-王媽媽"); see("連結 1"); tap("連結 1"); see("example.com"); shot("t12-links"); tap("照片 0"); see("這裡還沒有照片") }
    @Test fun `設定：常用回覆、提醒`() {
        open("settings/replies"); see("運費 60 元"); shot("t13-replies"); open("settings/remind"); see("安靜時段"); see("續保日"); shot("t13b-remind"); ui.onAllNodes(hasText("續保日", substring = true)).onFirst().performScrollTo().performClick(); wait("記住") { "續保日" in app.settings.current.dueFields }
        ui.onAllNodes(hasText("我現在上", substring = true)).onFirst().performScrollTo().performClick(); see("現在上哪一班"); shot("t13c-shift"); tap("大夜"); wait("班別") { app.settings.current.shift == "大夜" }
    }
}

/** 對話框裡有輸入框：模擬器在大螢幕設定下會一直重畫（最簡單的範例也會），所以用小螢幕測。 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w320dp-h470dp-mdpi")
class ToolDialogTest : ToolScreens() {
    private fun ok() { ui.onNode(hasText("好") and hasClickAction()).performClick(); ui.waitForIdle() }
    @Test fun `改常用回覆`() {
        open("settings/replies"); tap("今天客滿了"); see("改常用回覆"); shot("t14-edit"); tap("刪除"); gone("今天客滿了")
        tap("新增一句"); see("新增常用回覆"); ui.onAllNodes(hasSetTextAction()).onFirst().performTextInput("週一公休"); ui.onAllNodes(hasSetTextAction()).onLast().performTextInput("公休 營業"); ok()
        wait("存起來") { app.settings.current.replies.any { it.text == "週一公休" && it.words == listOf("公休", "營業") } }
    }
    @Test fun `註記、交件日、分類`() {
        open("chat/p-王媽媽"); see("運費多少"); icon("更多"); scrollTap("加註記"); see("棄單 2 次"); ui.onAllNodes(hasSetTextAction()).onLast().performTextInput("要先付訂金"); shot("t14b-warn"); ok(); see("⚠️ 要先付訂金")
        icon("更多"); scrollTap("設交件日"); see("交件"); shot("t14c-due"); ok(); wait("交件日") { app.marks.of("p-王媽媽").due.isNotEmpty() }; icon("更多"); scrollTap("放進分類"); see("新的分類"); shot("t14d-folder"); ui.onNode(hasText("客人") and hasClickAction()).performClick(); tap("放進去"); wait("分類") { app.marks.of("p-王媽媽").folder == "客人" && "客人" in app.settings.current.folders }
    }
    @Test fun `小螢幕：從搜尋進來，停在那一句`() { val m = runBlocking { dao.messages().first { "請假" in it.text }.id }; open("chat/p-王媽媽/$m"); see("老師好"); shot("t15-jump") }
}
