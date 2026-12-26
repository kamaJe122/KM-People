package com.kamaje122.kmpeople

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.screens.ChatScreen
import com.kamaje122.kmpeople.ui.screens.HomeScreen
import com.kamaje122.kmpeople.ui.screens.LinkScreen
import com.kamaje122.kmpeople.ui.screens.ProfileScreen
import com.kamaje122.kmpeople.ui.screens.SettingsPage
import com.kamaje122.kmpeople.ui.screens.SetupScreen
import com.kamaje122.kmpeople.ui.theme.KmTheme
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-xhdpi")
class ScreensTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val vm by lazy { MainViewModel(app) }
    private val went = mutableListOf<String>()
    private val rec get() = app.recorder
    private val now = System.currentTimeMillis() - 3_600_000

    @Before fun up() {
        fakeKeystore(); ReplyHub.clear(); SecretBox.setToken(app, "ntn_good_token")
        runBlocking {
            val soon = LocalDate.now().plusDays(3).withYear(1998).toString()
            FakeNotion(sampleRows().take(4) + listOf(
                row("00000000-0000-0000-0000-0000000000a1", "林小婷", "0900-000-011", soon, listOf("羽球", "大學同學"), nick = "婷婷", company = "晴天咖啡", address = "台中市測試路 2 號"),
                row("00000000-0000-0000-0000-0000000000a2", "Ray 張瑞", "0900-000-012", LocalDate.now().withYear(1990).toString(), listOf("客戶")),
                row("00000000-0000-0000-0000-0000000000a3", "黃阿姨", "0900-000-013", null, listOf("家人")), row("00000000-0000-0000-0000-0000000000a4", "周子涵", null, null, listOf("同事")),
            )).use { app.sync.base = it.base; app.settings.update { s -> s.copy(setupDone = true, notionDb = "ds-1", notionDbName = "人脈存摺") }; app.sync.run(); app.sync.notes(app.db.dao().people().first { p -> p.name == "陳小明" }) }
            val line = "jp.naver.line.android"; val h = 3_600_000L; val m = 60_000L
            rec.record(line, styled(app, listOf(Triple("陳小明", "週六羽球要報名嗎？", now - 26 * h), Triple(null, "要！幫我留位子", now - 26 * h + 3 * m), Triple("陳小明", "好，六點在老地方", now - 26 * h + 4 * m), Triple("陳小明", "記得帶拍子，上次你忘了，最後跟隔壁場借才能打 😂", now - 26 * h + 5 * m)), shortcut = "u1", reply = true), now)
            rec.record("com.instagram.android", styled(app, listOf(Triple("ming.example", "這張照片在哪拍的？好美", now - 5 * h)), shortcut = "i1"), now)
            rec.record("com.instagram.barcelona", plain(app, "Threads", "ming.example 回覆了你的串文：笑死", at = now - 2 * h), now)
            rec.record("com.discord", styled(app, listOf(Triple("陳小明", "上線嗎", now - 20 * m), Triple("陳小明", "三缺一", now - 19 * m)), shortcut = "d1"), now)
            rec.record(line, plain(app, "林小婷", "生日聚餐訂好了，禮拜六晚上七點", at = now - 40 * m), now)
            rec.record(line, styled(app, listOf(Triple("阿德", "場地我訂好了", now - 3 * h), Triple("林小婷", "讚", now - 2 * h)), group = "週六羽球團", shortcut = "g1"), now)
            rec.record("com.facebook.orca", styled(app, listOf(Triple("大華", "合約我下午傳給你", now - 30 * h)), shortcut = "f1"), now)
            rec.record(line, plain(app, "Ray 張瑞", "收到，謝謝", at = now - 80 * h), now)
            rec.read(app.db.dao().rooms().filter { it.name in setOf("Ray 張瑞", "ming.example") }.map { it.id })
        }
    }
    @After fun down() { ui.activityRule.scenario.moveToState(Lifecycle.State.DESTROYED); shutdown(app.scope, vm.viewModelScope) }

    private fun show(name: String, content: @Composable () -> Unit) {
        ui.setContent { KmTheme { Surface { content() } } }; shot(name)
    }
    private fun shot(name: String) {
        repeat(6) { ui.waitForIdle(); Thread.sleep(60) }
        val dir = System.getenv("KM_SHOTS") ?: return
        val v = ui.activity.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        File(dir).mkdirs(); File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun wait(ok: () -> Boolean) = ui.waitUntil(8_000) { ui.waitForIdle(); ok() }
    private fun id(n: String) = runBlocking { app.db.dao().people().first { it.name == n }.id }

    @Test fun chats() { show("1-chats") { HomeScreen(vm, went::add) }; ui.onNodeWithText("上線嗎", substring = true).assertDoesNotExist(); ui.onNodeWithText("三缺一").performClick(); assertEquals("chat/${id("陳小明")}", went.last()) }
    @Test fun chat() {
        show("2-chat") { ChatScreen(vm, id("陳小明"), went::add, {}, {}) }
        ui.onNodeWithText("0900-000-001", substring = true).assertExists(); ui.onNodeWithText("要！幫我留位子").assertExists()
        ui.onAllNodesWithText("IG")[0].performClick(); ui.waitForIdle(); ui.onNodeWithText("三缺一").assertDoesNotExist(); ui.onAllNodesWithText("IG")[0].performClick()
        ui.onNode(hasText("輸入訊息")).performTextInput("來了"); shot("2b-chat-typing")
        ui.onNodeWithContentDescription("送出").performClick(); wait { runBlocking { app.db.dao().messages().any { it.text == "來了" && it.out } } }; wait { ui.onAllNodesWithText("來了").fetchSemanticsNodes().size == 1 }
    }
    @Test fun unknown() { val r = runBlocking { app.db.dao().rooms().first { it.name == "大華" }.id }; show("3-unknown") { ChatScreen(vm, r, went::add, {}, {}) }; ui.onNodeWithText("王大華").performClick(); wait { runBlocking { app.db.dao().room(r)!!.personId } == id("王大華") } }
    @Test fun group() = show("4-group") { ChatScreen(vm, runBlocking { app.db.dao().rooms().first { it.isGroup }.id }, went::add, {}, {}) }
    @Test fun people() { vm.tab.value = 1; show("5-people") { HomeScreen(vm, went::add) } }
    @Test fun profile() {
        show("6-profile") { ProfileScreen(vm, id("陳小明"), went::add, {}) }
        ui.onNodeWithText("A100000001").assertDoesNotExist(); ui.onNodeWithText("👁 顯示").performScrollTo(); shot("6b-profile"); ui.onNodeWithText("👁 顯示").performClick(); wait { ui.onAllNodesWithText("A100000001").fetchSemanticsNodes().isNotEmpty() }; ui.onNodeWithText("A100000001").assertExists(); shot("6c-profile")
    }
    @Test fun link() = show("7-link") { LinkScreen(vm, runBlocking { app.db.dao().rooms().first { it.name == "大華" }.id }, went::add, {}, {}) }
    @Test fun settings() { vm.tab.value = 2; show("8-settings") { HomeScreen(vm, went::add) } }
    @Test fun notifications() = show("8b-notify") { SettingsPage(vm, "notify", went::add, {}) }
    @Test fun data() = show("8c-data") { SettingsPage(vm, "data", went::add, {}) }
    @Test fun trace() = show("8d-trace") { SettingsPage(vm, "trace", went::add, {}) }
    @Test fun `開始打字後，別的平台傳來也不會換地方`() {
        show("2d-target") { ChatScreen(vm, id("陳小明"), went::add, {}, {}) }
        ui.onNodeWithText("直接回到 LINE").assertExists(); ui.onNode(hasText("輸入訊息")).performTextInput("只給你看")
        runBlocking { rec.record("com.discord", styled(app, listOf(Triple("陳小明", "快來", now)), shortcut = "d1", reply = true), now) }
        wait { ui.onAllNodesWithText("快來").fetchSemanticsNodes().isNotEmpty() }; ui.onNodeWithText("直接回到 LINE").assertExists()
        ui.onNodeWithContentDescription("送出").performClick()
        wait { runBlocking { app.db.dao().messages().any { it.text == "只給你看" && it.roomId == app.db.dao().rooms().first { r -> r.platform == "line" && r.name == "陳小明" }.id } } }
    }

    @Test fun setup() { show("9-setup0") { SetupScreen(vm) {} }; ui.onNodeWithText("下一步").performClick(); ui.onNodeWithText("換一把金鑰或資料庫").performClick(); shot("9-setup1"); ui.onNodeWithText("4").performScrollTo(); shot("9-setup1b"); ui.onNodeWithText("下一步").performClick(); shot("9-setup2") }
    @Test fun dark() { app.settings.update { it.copy(theme = 2) }; show("d-chat") { ChatScreen(vm, id("陳小明"), went::add, {}, {}) } }
    @Test fun darkList() { app.settings.update { it.copy(theme = 2) }; show("d-chats") { HomeScreen(vm, went::add) } }
    @Test fun big() { app.settings.update { it.copy(fontScale = 1.3f) }; show("b-chat") { ChatScreen(vm, id("陳小明"), went::add, {}, {}) } }
    @Test fun empty() { show("e-before") { HomeScreen(vm, went::add) }; ui.onNodeWithText("三缺一").assertExists(); runBlocking { app.wipe() }; wait { ui.onAllNodesWithText("還沒有收到訊息").fetchSemanticsNodes().isNotEmpty() }; ui.onNodeWithText("三缺一").assertDoesNotExist(); shot("e-chats") }
}
