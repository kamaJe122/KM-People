package com.kamaje122.kmpeople

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageInfo
import android.graphics.Rect
import android.os.Bundle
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
    fun `LINE 通知入口失效時：自動複製 LINE 名稱並開到聊天分頁`() {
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
        assertEquals(LineSearch.CHAT_TAB_URI, launched.dataString)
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
        assertEquals("專案 A 群組", Clip.paste(app))
    }

    @Test
    fun `無障礙狀態機：先點上方搜尋列、略過底部訊息輸入框，找到搜尋框後填入並立即解除`() {
        val t0 = 1_000_000L
        LineSearch.arm("高一甲班親會", now = t0)

        // 畫面 1：聊天列表（上方有搜尋列、下方有個不相干的訊息輸入框）
        val listRoot = AccessibilityNodeInfo.obtain()
        val searchBtn = AccessibilityNodeInfo.obtain().apply {
            contentDescription = "搜尋"
            isClickable = true
            setBoundsInScreen(Rect(20, 80, 900, 180))
        }
        val bottomComposer = AccessibilityNodeInfo.obtain().apply {
            className = "android.widget.EditText"
            isEditable = true
            hintText = "輸入訊息"
            setBoundsInScreen(Rect(20, 1900, 900, 2050))
        }
        shadowOf(listRoot).addChild(searchBtn)
        shadowOf(listRoot).addChild(bottomComposer)

        val step1 = LineSearch.plan(listRoot, screenHeight = 2200)
        assertEquals(LineSearch.Action.CLICK_SEARCH, step1.action)
        assertEquals(searchBtn, step1.node)

        // 執行步驟 1：尚未填入文字，仍在待命
        assertFalse(LineSearch.execute(listRoot, screenHeight = 2200, now = t0 + 100))
        assertNotNull(LineSearch.peek(t0 + 200))

        // 畫面 2：點完搜尋後，畫面上方出現搜尋輸入框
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

        val step2 = LineSearch.plan(searchRoot, screenHeight = 2200)
        assertEquals(LineSearch.Action.FILL_QUERY, step2.action)

        assertTrue(LineSearch.execute(searchRoot, screenHeight = 2200, now = t0 + 500))
        assertEquals("高一甲班親會", filledText)
        assertNull("填入後必須立即解除待命", LineSearch.peek(t0 + 600))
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
    fun `設定頁看得到 LINE 自動搜尋說明與無障礙入口`() {
        open("settings/linesearch")
        see("LINE 自動搜尋")
        see("自動複製名稱＋開到 LINE 聊天頁")
        see("到無障礙設定開啟")
        see("隱私保護")
    }
}
