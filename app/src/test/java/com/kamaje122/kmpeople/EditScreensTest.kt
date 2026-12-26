package com.kamaje122.kmpeople

import android.graphics.Bitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import com.kamaje122.kmpeople.core.AppLock
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.ui.MainActivity
import com.kamaje122.kmpeople.ui.MainViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 用整個 App 走一遍：從通訊錄點進去、改、確認、存到（假的）Notion。 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-xhdpi")
class EditScreensTest {
    @get:Rule val ui = createEmptyComposeRule()
    private lateinit var w: FakeWorkspace; private lateinit var act: ActivityScenario<MainActivity>; private lateinit var vm: MainViewModel
    private val dao get() = app.db.dao()

    @Before fun up() {
        fakeKeystore(); SecretBox.setToken(app, "ntn_good_token"); w = FakeWorkspace(); app.sync.base = w.base; app.editor.settle = 1
        app.settings.update { it.copy(setupDone = true, notionDb = FakeWorkspace.DB, notionDbName = "人脈存摺", autoUpdate = false) }
        runBlocking { app.sync.run(); app.recorder.record("com.discord", styled(app, listOf(Triple("阿德", "上線嗎", System.currentTimeMillis())), shortcut = "d1"), System.currentTimeMillis()) }; w.log.clear()
        // 系統會把第一條測試的 App 記在靜態變數裡，不清掉的話，後面的畫面會連到已經關掉的 App
        ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").apply { isAccessible = true }.set(null, null)
        act = ActivityScenario.launch(MainActivity::class.java); act.onActivity { vm = ViewModelProvider(it)[MainViewModel::class.java] }
    }
    @After fun down() { act.moveToState(Lifecycle.State.DESTROYED); w.close(); shutdown(app.scope, vm.viewModelScope) }

    private fun shot(name: String) {
        repeat(5) { ui.waitForIdle(); Thread.sleep(50) }; val dir = System.getenv("KM_SHOTS") ?: return
        act.onActivity { a ->
            // 對話框是另一個視窗，疊上去一起畫
            val v = a.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b)
            val g = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null); val f = g.javaClass.getDeclaredField("mViews").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST") (f.get(g) as List<android.view.View>).forEachIndexed { i, x -> if (i > 0) { c.drawColor(0x66000000); c.save(); c.translate((v.width - x.width) / 2f, (v.height - x.height) / 2f); x.draw(c); c.restore() } else x.draw(c) }
            File(dir).mkdirs(); File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    private fun wait(why: String, ok: () -> Boolean) = try { ui.waitUntil(8_000) { ui.waitForIdle(); ok() } } catch (e: Throwable) { throw AssertionError("等不到：$why；畫面上有：" + runCatching { ui.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().joinToString("｜") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") ?: "" } }.getOrDefault("？").take(600) + "；請求：" + w.log.takeLast(4).map { it.first }, e) }
    private fun see(t: String) { wait(t) { ui.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty() } }
    private fun tap(t: String) { see(t); ui.onAllNodes(hasText(t, substring = true) and hasClickAction()).onFirst().performClick(); ui.waitForIdle() }
    private fun list() = ui.onAllNodes(hasScrollToNodeAction()).onFirst()
    private fun field(label: String) = run { wait("清單") { ui.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }; list().performScrollToNode(hasText(label)); ui.onNode(hasText(label) and hasSetTextAction()) }
    private fun section(t: String) { list().performScrollToNode(hasText(t)); tap(t) }
    private fun people(n: String) = runBlocking { dao.people().filter { it.name == n && !it.gone } }

    private fun openEdit() { tap("通訊錄"); tap("陳小明"); ui.onNodeWithText("陳小明").performClick(); tap("編輯資料"); see("還沒有修改") }

    @Test fun `改電話：看得到原本和改成，確認才寫入`() {
        openEdit(); ui.onNode(hasText("還沒有修改", substring = true) and hasClickAction()).assertIsNotEnabled(); shot("w1-edit")
        field("Phone").performTextReplacement("0911-222-333"); see("原本：0900-000-001"); shot("w2-changed"); tap("存到 Notion（改了 1 格）"); see("這樣改對嗎？"); see("改成：0911-222-333"); shot("w3-review"); assertTrue(w.writes().isEmpty())
        ui.onAllNodesWithText("存到 Notion").onLast().performClick(); wait("回到個人資料") { people("陳小明").single().phone == "0911-222-333" && ui.onAllNodesWithText("0911-222-333").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("""{"properties":{"Phone":{"phone_number":"0911-222-333"}}}""", w.writes().single().second.toString())
    }

    @Test fun `空格、小數點、日期打到一半都不會被吃掉`() {
        openEdit(); val f = field("綽號"); f.performTextInputSelection(TextRange(2)); f.performTextInput(" "); f.performTextInput("a"); f.assertTextContains("阿明 a")
        val d = field("出生年月日"); d.performTextInputSelection(TextRange(10)); for (c in " 09:00") d.performTextInput("$c"); d.assertTextContains("1995-03-05 09:00")
        d.performTextReplacement("明天"); see("日期看不懂"); ui.onNode(hasText("存到 Notion", substring = true) and hasClickAction()).assertIsNotEnabled(); shot("w4-wrong")
        d.performTextReplacement("民國84年3月5日"); ui.waitForIdle(); ui.onNode(hasText("改了 1 格", substring = true)).assertIsEnabled()
    }

    @Test fun `選項、關聯、機密、打勾`() {
        openEdit(); section("💼 工作"); list().performScrollToNode(hasText("公司")); ui.onNode(hasText("公司") and hasClickAction()).performClick(); see("完成（選了 1 個）")
        ui.onNode(hasSetTextAction() and hasText("找選項", substring = true)).performTextInput("海邊民宿"); shot("w5-options"); tap("新增「海邊民宿」"); tap("完成（選了 2 個）")
        section("🤝 關係"); list().performScrollToNode(hasText("家人")); shot("w6-relation"); ui.onNode(hasText("家人") and hasClickAction()).performClick(); see("Mia 林美雅"); tap("➕ 王大華"); shot("w7-people"); tap("完成（選了 2 個）")
        section("🔒 機密資料"); field("身分證字號").performTextReplacement("B200000002"); section("📋 其他"); list().performScrollToNode(hasText("吃素")); tap("吃素")
        tap("改了 4 格"); see("內容不顯示"); assertTrue(ui.onAllNodesWithText("改成：B200000002").fetchSemanticsNodes().isEmpty()); see("Mia 林美雅、王大華"); shot("w8-review"); ui.onAllNodesWithText("存到 Notion").onLast().performClick()
        wait("存好") { w.writes().isNotEmpty() && w.prop(1, "吃素").getBoolean("checkbox") }; assertEquals(2, w.prop(1, "公司").getJSONArray("multi_select").length()); assertEquals(2, w.prop(1, "家人").getJSONArray("relation").length()); assertEquals(setOf("公司", "家人", "身分證字號", "吃素"), w.writes().single().second.getJSONObject("properties").keys().asSequence().toSet())
        see("個人資料")
    }

    @Test fun `不認識的人：直接新增，聊天室歸給他`() {
        tap("上線嗎"); see("新增到通訊錄"); tap("從通訊錄選"); shot("w9-link"); tap("通訊錄沒有他，新增一位"); see("新增聯絡人"); see("阿德"); field("Phone").performTextInput("0977"); shot("w10-new"); tap("存到 Notion"); see("新增「阿德」？"); ui.onAllNodesWithText("存到 Notion").onLast().performClick()
        wait("聊天室歸給他") { people("阿德").singleOrNull()?.let { p -> runBlocking { dao.rooms() }.single().personId == p.id } == true }; see("上線嗎"); see("0977"); assertEquals(1, w.writes().size)
    }

    @Test fun `新增欄位後馬上能填；撞名會說`() {
        openEdit(); tap("新增欄位"); see("這一格要填什麼？"); ui.onNode(hasSetTextAction() and hasText("欄位名稱")).performTextInput("Phone"); tap("新增到 Notion"); see("已經有「Phone」這個欄位了"); assertTrue(w.writes().isEmpty())
        ui.onNode(hasSetTextAction() and hasText("欄位名稱")).performTextReplacement("血型"); tap("🔘 單選"); shot("w11-field"); tap("新增到 Notion"); see("🆕 剛新增的欄位"); shot("w12-added"); assertEquals("select", w.schema.getValue("血型").getString("type"))
        list().performScrollToNode(hasText("血型")); ui.onNode(hasText("血型") and hasClickAction()).performClick(); ui.onNode(hasSetTextAction() and hasText("找選項", substring = true)).performTextInput("O"); tap("新增「O」"); tap("改了 1 格"); ui.onAllNodesWithText("存到 Notion").onLast().performClick()
        wait("存好") { !w.prop(1, "血型").isNull("select") }; see("血型"); see("O")
    }

    @Test fun `沒權限時教怎麼打開，打的字還在，再按一次就成功`() {
        w.powers = setOf("read"); openEdit(); field("Email").performTextInput("ming@example.com"); tap("改了 1 格"); ui.onAllNodesWithText("存到 Notion").onLast().performClick()
        see("Notion 還不准 App 修改"); shot("w13-access"); tap("等一下"); field("Email").assertTextContains("ming@example.com"); w.powers = w.powers + "update"; tap("改了 1 格"); ui.onAllNodesWithText("存到 Notion").onLast().performClick(); wait("存好") { people("陳小明").single().email == "ming@example.com" }
    }

    @Test fun `別人剛改過，會問要用誰的`() {
        openEdit(); field("Phone").performTextReplacement("0911"); w.prop(1, "Phone").put("phone_number", "0999"); tap("改了 1 格"); ui.onAllNodesWithText("存到 Notion").onLast().performClick(); see("Notion 上剛剛有人改過"); see("Notion 現在：0999"); shot("w14-clash"); assertTrue(w.writes().isEmpty()); tap("用我打的"); wait("存好") { w.prop(1, "Phone").optString("phone_number") == "0911" }
    }

    @Test fun `上鎖再解開、轉螢幕，都停在原地而且字還在；離開前會問`() {
        openEdit(); field("Phone").performTextReplacement("0911"); AppLock.unlocked.value = true; app.settings.update { it.copy(pinHash = "x") }; ui.waitForIdle()
        AppLock.unlocked.value = false; see("已上鎖"); assertFalse(ui.onAllNodesWithText("Phone").fetchSemanticsNodes().isNotEmpty()); AppLock.unlocked.value = true; see("改了 1 格"); field("Phone").assertTextContains("0911")
        act.recreate(); see("改了 1 格"); field("Phone").assertTextContains("0911")
        ui.onNodeWithContentDescription("返回").performClick(); see("不存就離開？"); tap("取消"); ui.onNodeWithContentDescription("返回").performClick(); tap("不存，離開"); see("編輯資料"); assertTrue(w.writes().isEmpty())
        tap("編輯資料"); see("還沒有修改"); app.settings.update { it.copy(pinHash = "") }
    }

    @Test fun `沒有網路時說清楚，連上再試`() {
        openEdit(); ui.onNodeWithContentDescription("返回").performClick(); val good = app.sync.base; app.sync.base = "http://127.0.0.1:1"; tap("編輯資料"); see("打不開"); shot("w15-offline"); app.sync.base = good; tap("再試一次"); see("還沒有修改")
    }

    @Test fun `通訊錄和設定都有新增`() { tap("通訊錄"); see("➕ 新增聯絡人"); shot("w16-people"); tap("設定"); tap("Notion 通訊錄"); see("🧩 新增欄位"); shot("w17-settings"); tap("🧩 新增欄位"); see("這一格要填什麼？") }
}
