package com.kamaje122.kmpeople

import android.app.Notification
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.notify.NotificationParser
import com.kamaje122.kmpeople.notify.Parsed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ParserTest {
    private fun p(pkg: String, n: Notification) = NotificationParser.parse(pkg, n, T0 + 5)
    private fun chat(pkg: String, n: Notification) = p(pkg, n) as Parsed.Chat
    private val LINE = "jp.naver.line.android"

    @Test fun `LINE 一對一`() {
        val r = chat(LINE, plain(app, "陳小明", "明天幾點？"))
        assertEquals(Platform.LINE, r.platform); assertEquals("陳小明", r.name); assertFalse(r.isGroup); assertEquals("明天幾點？", r.messages.single().text); assertEquals(T0, r.messages.single().at)
    }

    @Test fun `LINE 群組分得出群名和發言者`() {
        val r = chat(LINE, plain(app, "陳小明", "我到了") { extras.putCharSequence(Notification.EXTRA_CONVERSATION_TITLE, "羽球團") })
        assertTrue(r.isGroup); assertEquals("羽球團", r.name); assertEquals("陳小明", r.messages.single().sender)
    }

    @Test fun `七個平台的對話格式都讀得到`() {
        mapOf("com.facebook.orca" to Platform.FB, "com.instagram.android" to Platform.IG, "com.instagram.barcelona" to Platform.THREADS, "com.discord" to Platform.DC, "com.whatsapp" to Platform.WHATSAPP, "com.google.android.apps.messaging" to Platform.SMS, LINE to Platform.LINE).forEach { (pkg, pf) ->
            val r = chat(pkg, styled(app, listOf(Triple("陳小明", "嗨", T0), Triple(null, "你好", T0 + 1000), Triple("陳小明", "在嗎", T0 + 2000)), shortcut = "room-1"))
            assertEquals(pf, r.platform); assertEquals("room-1", r.rawKey); assertEquals("陳小明", r.name); assertTrue(r.styled)
            assertEquals(listOf(false, true, false), r.messages.map { it.out }); assertEquals(listOf("嗨", "你好", "在嗎"), r.messages.map { it.text })
        }
    }

    @Test fun `群組對話格式`() {
        val r = chat("com.discord", styled(app, listOf(Triple("小熊", "開打", T0), Triple("阿虎", "來了", T0 + 1)), group = "#一般 (遊戲群)"))
        assertTrue(r.isGroup); assertEquals("#一般 (遊戲群)", r.name); assertEquals(listOf("小熊", "阿虎"), r.messages.map { it.sender })
    }

    @Test fun `沒標群組但標題不是發言者，也當群組`() {
        fun n(conv: String) = androidx.core.app.NotificationCompat.Builder(app, "m").setSmallIcon(1).setStyle(androidx.core.app.NotificationCompat.MessagingStyle(androidx.core.app.Person.Builder().setName("我").build()).setConversationTitle(conv).setGroupConversation(false).addMessage("嗨", T0, androidx.core.app.Person.Builder().setName("陳小明").build())).build()
        chat(LINE, n("羽球團")).let { assertTrue(it.isGroup); assertEquals("羽球團", it.name); assertEquals("陳小明", it.messages.single().sender) }
        chat("com.instagram.android", n("陳小明 (my.account)")).let { assertFalse(it.isGroup); assertEquals("陳小明", it.name) }
    }

    @Test fun `不該記的都略過`() {
        val skip = listOf(
            "com.spotify.music" to plain(app, "歌手", "歌名"),
            LINE to plain(app, "LINE", "LINE 執行中"),
            LINE to plain(app, "陳小明", "LINE通話來電中", category = Notification.CATEGORY_CALL),
            LINE to plain(app, "陳小明", null),
            LINE to plain(app, "陳小明", "3則新訊息"),
            "com.instagram.android" to plain(app, "Instagram", "看看有什麼新鮮事"),
            LINE to plain(app, "LINE", "2 則新訊息") { setGroup("g"); setGroupSummary(true) },
            "com.discord" to plain(app, "陳小明", "語音中") { setOngoing(true) },
        )
        skip.forEach { (pkg, n) -> assertTrue(n.extras.toString(), p(pkg, n) is Parsed.Skip) }
    }

    @Test fun `聊到打電話的句子不會被當成來電`() {
        listOf("視訊通話改到九點可以嗎？", "剛剛來電的是誰？你認識嗎", "通話中，等我一下。").forEach { assertEquals(it, chat(LINE, plain(app, "陳小明", it)).messages.single().text) }
    }

    @Test fun `未接來電記一筆，響鈴和通話中不記`() {
        listOf("您有1通未接來電", "未接來電 (2)", "未接來電", "Missed video call", "2 missed calls").forEach { val c = chat(LINE, plain(app, "陳小明", it)); assertTrue(it, c.messages.single().call); assertEquals("陳小明", c.name) }
        listOf("LINE語音通話來電中…", "正在撥打LINE通話", "Incoming LINE call", "通話結束 03:21", "📞 視訊通話").forEach { assertTrue(it, p(LINE, plain(app, "陳小明", it)) is Parsed.Skip) }
    }

    @Test fun `貼文互動認得出是誰`() {
        val a = chat("com.instagram.barcelona", plain(app, "Threads", "ming.example 回覆了你：真的假的"))
        assertTrue(a.activity); assertEquals("ming.example", a.name)
        val b = chat("com.facebook.katana", plain(app, "Facebook", "陳小明 回應了你的貼文：「今天天氣真好」"))
        assertTrue(b.activity); assertEquals("陳小明", b.name)
        val c = chat("com.facebook.katana", plain(app, "Facebook", "陳小明在一則留言中提到你"))
        assertEquals("陳小明", c.name)
        assertTrue(p("com.facebook.katana", plain(app, "Facebook", "你有 3 個回憶可以回顧")) is Parsed.Skip)
        assertTrue(p("com.facebook.katana", plain(app, "Facebook", "陳小明和其他 5 人對你的貼文按讚")).let { it is Parsed.Chat && it.name == "陳小明" })
    }

    @Test fun `時間壞掉時改用收到的時間`() = assertEquals(T0 + 5, chat(LINE, plain(app, "陳小明", "嗨", at = T0 * 2)).messages.single().at)
}
