package com.kamaje122.kmpeople

import android.content.Intent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ActivityScenario
import com.kamaje122.kmpeople.core.RealmShortcuts
import com.kamaje122.kmpeople.data.Backup
import com.kamaje122.kmpeople.data.RealmMode
import com.kamaje122.kmpeople.data.Spot
import com.kamaje122.kmpeople.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.abs

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-xhdpi")
class RealmTest : ToolScreens() {

    @Test
    fun `桌面長按小圖示捷徑：空狀態、多領域排序、超過四個自動收合`() {
        app.realms.change { emptyList() }
        RealmShortcuts.sync(app, app.realms.current)
        val s0 = ShortcutManagerCompat.getDynamicShortcuts(app)
        assertEquals(1, s0.size)
        assertEquals("realms", s0[0].intent.getStringExtra(MainActivity.PAGE))

        val r1 = app.realms.add("工作", "💼", RealmMode.LIST)
        val r2 = app.realms.add("社團", "🎮", RealmMode.GRID)
        val s2 = ShortcutManagerCompat.getDynamicShortcuts(app).sortedBy { it.rank }
        assertEquals(3, s2.size)
        assertEquals("realm/${r1.id}", s2[0].intent.getStringExtra(MainActivity.PAGE))
        assertEquals("realm/${r2.id}", s2[1].intent.getStringExtra(MainActivity.PAGE))
        assertEquals("realms", s2[2].intent.getStringExtra(MainActivity.PAGE))

        // 調整順序後，桌面長按第 1 格跟著換成「社團」
        app.realms.move(1, -1)
        val moved = ShortcutManagerCompat.getDynamicShortcuts(app).sortedBy { it.rank }
        assertEquals("realm/${r2.id}", moved[0].intent.getStringExtra(MainActivity.PAGE))

        // 超過 4 個領域時，前 3 個直接開啟，第 4 個進入「更多領域」選單
        app.realms.add("家人", "🏠", RealmMode.BOARD)
        app.realms.add("專案 A", "🔥", RealmMode.LIST)
        app.realms.add("讀書會", "🎓", RealmMode.GRID)
        val s5 = ShortcutManagerCompat.getDynamicShortcuts(app).sortedBy { it.rank }
        assertEquals(4, s5.size)
        assertEquals("realms", s5[3].intent.getStringExtra(MainActivity.PAGE))
        assertTrue(s5[3].shortLabel.toString().contains("更多領域"))
    }

    @Test
    fun `備份與還原：領域、白板座標、預設開啟平台完整保留`() = runBlocking {
        app.realms.change { emptyList() }
        val r = app.realms.add("VIP 客戶", "⭐", RealmMode.BOARD, listOf("p-王媽媽", "p-張建國"))
        app.realms.setSpot(r.id, "p-王媽媽", Spot(188.5f, 240f))
        app.marks.update("p-王媽媽") { it.copy(openWith = "ig", folder = "客人") }

        val rooms = dao.rooms()
        val msgs = dao.messages()
        val raw = Backup.export(rooms, msgs, "secret123", app.own())

        app.realms.change { emptyList() }
        app.marks.change { emptyMap() }
        assertEquals(0, app.realms.current.size)

        app.restore(Backup.import(raw, "secret123"))
        val restored = app.realms.current.single()
        assertEquals("VIP 客戶", restored.name)
        assertEquals(RealmMode.BOARD, restored.mode)
        assertEquals(listOf("p-王媽媽", "p-張建國"), restored.members)
        assertEquals(188.5f, restored.spots["p-王媽媽"]!!.x, 0.2f)
        assertEquals(240f, restored.spots["p-王媽媽"]!!.y, 0.2f)
        assertEquals("ig", app.marks.of("p-王媽媽").openWith)
        // 領域與原本的「分類」互不干擾
        assertEquals("客人", app.marks.of("p-王媽媽").folder)
    }

    @Test
    fun `三種模式切換（列表／雙欄圖像／自由白板拖曳）與點擊預設開啟指定平台`() {
        app.realms.change { emptyList() }
        // 幫王媽媽補上 IG 帳號，測試點擊時直接跳轉指定平台（IG）而不是預設的 LINE
        runBlocking {
            val mom = dao.person("p-王媽媽")!!
            dao.upsertPeople(listOf(mom.copy(instagram = "https://www.instagram.com/wang.mom.test/")))
        }
        val groupRoom = runBlocking { dao.rooms().first { it.isGroup }.id }
        val r = app.realms.add("家長與班級", "🎓", RealmMode.LIST, listOf(groupRoom, "p-王媽媽", "p-張建國"))
        // 同一個聊天室也可以同時放進另一個領域
        app.realms.add("重點追蹤", "⭐", RealmMode.GRID, listOf("p-王媽媽"))

        open("realm/${r.id}")

        // 1. 列表模式：一行一間聊天室
        see("☰ 列表")
        see("高一甲班親會")
        see("王媽媽")
        see("張建國")
        val listBoundsA = ui.onAllNodesWithText("高一甲班親會").onFirst().fetchSemanticsNode().boundsInRoot
        val listBoundsB = ui.onAllNodesWithText("王媽媽").onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("列表模式應該上下排成不同行 (A=$listBoundsA, B=$listBoundsB)", abs(listBoundsA.top - listBoundsB.top) > 40f)

        // 2. 圖像模式：兩個聊天室一行（前兩間左右並排在同一列，第三間在下一列）
        tap("🖼 圖像")
        assertEquals(RealmMode.GRID, app.realms.current.first { it.id == r.id }.mode)
        val gridA = ui.onAllNodesWithText("高一甲班親會").onFirst().fetchSemanticsNode().boundsInRoot
        val gridB = ui.onAllNodesWithText("王媽媽").onFirst().fetchSemanticsNode().boundsInRoot
        val gridC = ui.onAllNodesWithText("張建國").onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("圖像模式前兩個聊天室應在同一行並排 (A=$gridA, B=$gridB)", abs(gridA.top - gridB.top) < 15f && gridB.left > gridA.left)
        assertTrue("圖像模式第三個聊天室應換到第二行 (A=$gridA, C=$gridC)", gridC.top > gridA.bottom)

        // 3. 白板模式：自由拖曳改變某個聊天室擺放位置
        tap("📌 白板")
        assertEquals(RealmMode.BOARD, app.realms.current.first { it.id == r.id }.mode)
        val beforeSpot = app.realms.current.first { it.id == r.id }.spotOf("p-王媽媽", 1)
        ui.onNodeWithContentDescription("白板項目 王媽媽").performTouchInput {
            down(center)
            moveBy(Offset(90f, 130f))
            up()
        }
        ui.waitForIdle()
        val afterSpot = app.realms.current.first { it.id == r.id }.spots["p-王媽媽"]
        assertNotNull("拖曳後應該記住白板上的自訂座標", afterSpot)
        assertTrue("白板 X 座標應往右移", afterSpot!!.x > beforeSpot.x + 20f)
        assertTrue("白板 Y 座標應往下移", afterSpot.y > beforeSpot.y + 30f)

        // 4. 點擊聊天室設定預設開啟指定的聊天平台：把王媽媽指定為開啟 Instagram
        tap("☰ 列表")
        ui.onNode(hasContentDescription("王媽媽 預設開啟", substring = true)).performClick()
        ui.waitForIdle()
        see("點擊「王媽媽」時預設開啟")
        tap("Instagram")
        wait("記住指定平台 IG") { app.marks.of("p-王媽媽").openWith == "ig" }

        // 清掉先前的啟動紀錄，點擊王媽媽應該直接跳轉打開 Instagram 網址
        while (shadowOf(app).nextStartedActivity != null) { /* clear */ }
        ui.onAllNodes(hasText("王媽媽") and hasClickAction()).onFirst().performClick()
        ui.waitForIdle()
        val launched = shadowOf(app).nextStartedActivity
        assertNotNull("點擊後應該直接啟動外部聊天平台 Intent", launched)
        assertEquals(Intent.ACTION_VIEW, launched.action)
        assertTrue("應該打開指定的 Instagram 連結，實際為：${launched.dataString}", launched.dataString.orEmpty().contains("instagram.com/wang.mom.test"))

        // 改設成「留在 KM 人脈聊天室」，點擊就會打開 App 內合併對話頁
        ui.onNode(hasContentDescription("王媽媽 預設開啟", substring = true)).performClick()
        ui.waitForIdle()
        tap("留在 KM 人脈聊天室")
        wait("記住留在 KM 人脈") { app.marks.of("p-王媽媽").openWith == "km" }
        ui.onAllNodes(hasText("王媽媽") and hasClickAction()).onFirst().performClick()
        ui.waitForIdle()
        see("老師好，小明今天請假")
    }

    @Test
    fun `從桌面長按捷徑直接開啟指定領域，且陌生聊天室認人後仍留在領域內`() {
        app.realms.change { emptyList() }
        val strangerRoom = runBlocking { dao.rooms().first { it.name == "陌生人甲" }.id }
        val work = app.realms.add("買方追蹤", "🏠", RealmMode.GRID, listOf(strangerRoom))

        // 模擬使用者在桌面長按 KM 人脈小圖示後點選「買方追蹤」捷徑冷啟動 App
        val shortcutIntent = ShortcutManagerCompat.getDynamicShortcuts(app)
            .first { it.id == RealmShortcuts.idOf(work.id) }.intent
        act.moveToState(androidx.lifecycle.Lifecycle.State.DESTROYED)
        act = ActivityScenario.launch(shortcutIntent)
        act.onActivity { vm = androidx.lifecycle.ViewModelProvider(it)[com.kamaje122.kmpeople.ui.MainViewModel::class.java] }

        see("🏠 買方追蹤")
        see("陌生人甲")

        // 後來把「陌生人甲」認出來是通訊錄裡的「陳太太」，領域裡會自動接手顯示「陳太太」不會消失
        runBlocking { app.recorder.assign(strangerRoom, "p-陳太太") }
        see("陳太太")
    }
}

/** 對話框裡有輸入框：比照 ToolDialogTest 使用小螢幕設定避免 Robolectric 重畫迴圈。 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w320dp-h470dp-mdpi")
class RealmDialogTest : ToolScreens() {
    @Test
    fun `從主畫面進入領域頁、建立新領域並勾選聊天室`() {
        app.realms.change { emptyList() }
        tap("🌐 領域")
        see("還沒有建立領域")
        tap("新增領域")
        see("建立新的領域")
        ui.onAllNodes(hasSetTextAction()).onFirst().performTextInput("家長與班級")
        tap("下一步：選聊天室")

        see("家長與班級 的聊天室")
        tap("高一甲班親會")
        tap("張建國")
        ui.onAllNodes(hasSetTextAction()).onFirst().performTextInput("王媽媽")
        see("王小明的媽媽")
        ui.onAllNodes(hasText("王小明的媽媽") and hasClickAction()).onFirst().performClick()
        ui.waitForIdle()
        tap("完成")

        see("家長與班級")
        see("高一甲班親會")
        see("張建國")
        assertEquals(1, app.realms.current.size)
        assertEquals(3, app.realms.current.single().members.size)
    }
}
