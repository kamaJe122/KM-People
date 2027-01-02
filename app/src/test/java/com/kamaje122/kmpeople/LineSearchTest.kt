package com.kamaje122.kmpeople

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageInfo
import android.graphics.Rect
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.ExperimentalTestApi
import com.kamaje122.kmpeople.core.LineSearch
import com.kamaje122.kmpeople.core.LineSearchService
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.data.ChatRoom
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.ui.common.Clip
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class LineSearchTest {

    @Before
    fun setUp() {
        ReplyHub.clear()
        LineSearch.clear()
        Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "")
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = LineSearch.LINE_PKG })
    }

    @After
    fun tearDown() {
        LineSearch.clear()
        ReplyHub.clear()
    }

    @Test
    fun `LINE 通知入口失效時：自動複製 LINE 名稱並優先用原生 line scheme 開到聊天分頁`() {
        val group = ChatRoom(id = "line:g-1", platform = Platform.LINE.id, name = "高一甲班親會", isGroup = true)
        while (shadowOf(app).nextStartedActivity != null) { /* clear */ }

        val msg = ReplyHub.open(app, group, person = null, alone = true)
        assertNotNull(msg)
        assertTrue("提示應包含已複製與聊天室名稱，實際：$msg", msg!!.contains("已複製「高一甲班親會」"))
        assertEquals("高一甲班親會", Clip.paste(app))
        assertNull("未開無障礙時不應待命自動搜尋", LineSearch.peek())

        val launched = shadowOf(app).nextStartedActivity
        assertNotNull("應該啟動 LINE 聊天分頁 Intent", launched)
        assertEquals(Intent.ACTION_VIEW, launched.action)
        assertEquals(LineSearch.LINE_PKG, launched.`package`)
        assertEquals(LineSearch.NATIVE_CHAT_TAB_URI, launched.dataString)
    }

    @Test
    fun `同一聊天室不同 roomId（例如匯入或 Beeper），仍可依平台與名稱吃到通知直達入口`() {
        val pi = PendingIntent.getActivity(app, 99, Intent("test.line.direct").setPackage(app.packageName), PendingIntent.FLAG_IMMUTABLE)
        val n = plain(app, "高一甲班親會", "明天開會") { setContentIntent(pi) }
        ReplyHub.remember("notif-room-id", n, post = false, platform = Platform.LINE, name = "高一甲班親會")

        val importedRoom = ChatRoom(id = "imported-room-id", platform = Platform.LINE.id, name = "高一甲班親會", isGroup = true)
        val msg = ReplyHub.open(app, importedRoom, person = null, alone = true)
        assertNull("應直接透過名稱對應的通知 PendingIntent 開啟，不落入搜尋退路", msg)
    }

    @Test
    fun `透過 Courier 複製回覆文字打開 LINE 時，不應覆蓋使用者複製的回覆文字`() {
        val group = ChatRoom(id = "line:g-2", platform = Platform.LINE.id, name = "週六羽球團", isGroup = true)
        Clip.copySilent(app, "我五分鐘後到")

        val msg = ReplyHub.open(app, group, person = null, alone = true, copyName = false)
        assertNotNull(msg)
        assertTrue("應提醒使用者搜尋名稱，實際：$msg", msg!!.contains("週六羽球團"))
        assertEquals("剪貼簿裡原本的回覆文字必須保留", "我五分鐘後到", Clip.paste(app))
    }

    @Test
    fun `開啟無障礙服務後，LINE 失效會自動待命搜尋並回傳對應提示`() {
        val serviceName = ComponentName(app, LineSearchService::class.java).flattenToString()
        Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, serviceName)
        assertTrue(LineSearch.isEnabled(app))

        val group = ChatRoom(id = "line:g-3", platform = Platform.LINE.id, name = "專案 A 群組", isGroup = true)
        val msg = ReplyHub.open(app, group, person = null, alone = true)
        assertNotNull(msg)
        assertTrue("提示應顯示正在搜尋，實際：$msg", msg!!.contains("正在 LINE 搜尋「專案 A 群組」"))
        assertEquals("專案 A 群組", LineSearch.peek()?.query)
        assertEquals(true, LineSearch.peek()?.autoEnter)
        assertEquals("專案 A 群組", Clip.paste(app))
    }

    @Test
    fun `無障礙完整流程：停在別間先退回、點搜尋、填名稱、找到同名群組（含人數後綴）直接點進去`() {
        val t0 = 1_000_000L
        LineSearch.arm("高一甲班親會", autoEnter = true, now = t0)

        // 畫面 0：LINE 正停在別的聊天室（底部有訊息框、上方沒有搜尋列）→ 先退回一次
        val otherChatRoot = AccessibilityNodeInfo.obtain()
        val otherComposer = AccessibilityNodeInfo.obtain().apply {
            className = "android.widget.EditText"
            isEditable = true
            hintText = "輸入訊息"
            setBoundsInScreen(Rect(20, 1900, 900, 2050))
        }
        shadowOf(otherChatRoot).addChild(otherComposer)
        var backed = 0
        assertFalse(LineSearch.execute(otherChatRoot, screenHeight = 2200, now = t0 + 50) { backed++; true })
        assertEquals(1, backed)

        // 畫面 1：退回聊天列表（上方有搜尋列）→ 點搜尋列
        val listRoot = AccessibilityNodeInfo.obtain()
        val searchBtn = AccessibilityNodeInfo.obtain().apply {
            contentDescription = "搜尋"
            isClickable = true
            setBoundsInScreen(Rect(20, 80, 900, 180))
        }
        shadowOf(listRoot).addChild(searchBtn)
        assertEquals(LineSearch.Action.CLICK_SEARCH, LineSearch.plan(listRoot, 2200, LineSearch.peek(t0 + 150), t0 + 150).action)
        assertFalse(LineSearch.execute(listRoot, screenHeight = 2200, now = t0 + 150))

        // 畫面 2：搜尋頁出現上方 EditText → 填入名稱，因為 autoEnter=true 繼續等搜尋結果
        val searchRoot = AccessibilityNodeInfo.obtain()
        var filledText = ""
        val searchInput = AccessibilityNodeInfo.obtain().apply {
            className = "android.widget.EditText"
            isEditable = true
            hintText = "搜尋"
            setBoundsInScreen(Rect(40, 80, 900, 190))
        }
        shadowOf(searchInput).setOnPerformActionListener { action, arguments ->
            if (action == AccessibilityNodeInfo.ACTION_SET_TEXT) {
                filledText = arguments?.getCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE)?.toString().orEmpty()
            }
            true
        }
        shadowOf(searchRoot).addChild(searchInput)
        assertFalse(LineSearch.execute(searchRoot, screenHeight = 2200, now = t0 + 500))
        assertEquals("高一甲班親會", filledText)
        assertNotNull("autoEnter 開啟時，填完搜尋詞後應繼續等結果出現", LineSearch.peek(t0 + 550))

        // 畫面 3：搜尋結果出現（包含非完全相符的項目，以及帶人數的同名群組「高一甲班親會 (12)」）
        val resultRoot = AccessibilityNodeInfo.obtain()
        val inputWithQuery = AccessibilityNodeInfo.obtain().apply {
            className = "android.widget.EditText"
            isEditable = true
            text = "高一甲班親會"
            isClickable = true
            setBoundsInScreen(Rect(40, 80, 900, 190))
        }
        var clickedWrong = false
        val wrongRow = AccessibilityNodeInfo.obtain().apply {
            text = "高一甲班親會 2026"
            isClickable = true
            setBoundsInScreen(Rect(40, 320, 900, 440))
        }
        shadowOf(wrongRow).setOnPerformActionListener { _, _ -> clickedWrong = true; true }
        var clickedRight = false
        val rightRow = AccessibilityNodeInfo.obtain().apply {
            text = "高一甲班親會 (12)"
            isClickable = true
            setBoundsInScreen(Rect(40, 460, 900, 580))
        }
        shadowOf(rightRow).setOnPerformActionListener { action, _ ->
            if (action == AccessibilityNodeInfo.ACTION_CLICK) clickedRight = true
            true
        }
        shadowOf(resultRoot).addChild(inputWithQuery)
        shadowOf(resultRoot).addChild(wrongRow)
        shadowOf(resultRoot).addChild(rightRow)

        assertTrue(LineSearch.execute(resultRoot, screenHeight = 2200, now = t0 + 900))
        assertFalse("絕不可點到名稱不完全相符的聊天室", clickedWrong)
        assertTrue("應自動點擊完全同名的群組結果（容許人數後綴）", clickedRight)
        assertNull("點進聊天室後必須立刻解除待命", LineSearch.peek(t0 + 950))
    }

    @Test
    fun `關掉自動點進去時，填完搜尋詞就停在搜尋結果並解除待命`() {
        val t0 = 2_000_000L
        LineSearch.arm("王小明", autoEnter = false, now = t0)
        val root = AccessibilityNodeInfo.obtain()
        val input = AccessibilityNodeInfo.obtain().apply {
            className = "android.widget.EditText"
            isEditable = true
            hintText = "搜尋"
            setBoundsInScreen(Rect(40, 80, 900, 190))
        }
        shadowOf(root).addChild(input)
        assertTrue(LineSearch.execute(root, screenHeight = 2200, now = t0 + 100))
        assertNull(LineSearch.peek(t0 + 200))
    }

    @Test
    fun `待命超過 12 秒會自動失效，不干擾後續正常使用 LINE`() {
        val t0 = 5_000_000L
        LineSearch.arm("王小明", now = t0)
        assertNotNull(LineSearch.peek(t0 + 11_999))
        assertNull(LineSearch.peek(t0 + LineSearch.TTL_MS + 1))
    }
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-xhdpi")
class LineSearchScreenTest : ToolScreens() {
    @Test
    fun `設定頁看得到 LINE 自動搜尋說明、自動點進去開關與無障礙入口`() {
        open("settings/linesearch")
        see("LINE 自動搜尋")
        see("找到完全同名就自動點進去")
        see("到無障礙設定開啟")
        see("隱私保護")
    }
}
