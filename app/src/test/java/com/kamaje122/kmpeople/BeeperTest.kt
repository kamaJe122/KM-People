package com.kamaje122.kmpeople

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.kamaje122.kmpeople.core.Beeper
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.data.Platform
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** 假的 Beeper：照官方文件的網址和欄位回答，新的在前面。 */
class FakeBeeper : ContentProvider() {
    class Chat(val id: String, val title: String, val proto: String, val one: Boolean = true, var unread: Int = 0, val rows: MutableList<Row> = mutableListOf()) { val at get() = rows.maxOfOrNull { it.at } ?: 0 }
    class Row(val id: String, val who: String, val text: String, val at: Long, val me: Boolean = false, val type: String = "TEXT", val deleted: Boolean = false)
    val chats = mutableListOf<Chat>(); val sent = mutableListOf<Pair<String, String>>(); var refuse = false; var dead = false; var asked = 0

    fun plug() { shadowOf(app).grantPermissions(Beeper.READ, Beeper.SEND); shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply { packageName = Beeper.PKG }); app.beeper.turnOn() }
    override fun onCreate() = true
    @Synchronized override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? {
        if (refuse) throw SecurityException(); if (dead) return null
        val limit = u.getQueryParameter("limit")!!.toInt(); val offset = u.getQueryParameter("offset")!!.toInt()
        return if (u.path == "/chats") MatrixCursor(arrayOf("roomId", "title", "protocol", "unreadCount", "timestamp", "oneToOne")).apply { chats.sortedByDescending { it.at }.drop(offset).take(limit).forEach { addRow(arrayOf<Any?>(it.id, it.title, it.proto, it.unread, it.at, if (it.one) 1 else 0)) } }
        else MatrixCursor(arrayOf("roomId", "originalId", "displayName", "text_content", "timestamp", "isSentByMe", "isDeleted", "type")).apply {
            asked++; chats.first { it.id == u.getQueryParameter("roomIds") }.let { c -> c.rows.sortedByDescending { it.at }.drop(offset).take(limit).forEach { addRow(arrayOf<Any?>(c.id, it.id, it.who, it.text, it.at, if (it.me) 1 else 0, if (it.deleted) 1 else 0, it.type)) } }
        }
    }
    override fun insert(u: Uri, v: ContentValues?): Uri? { checkNotNull(v); if (dead) return null; sent += u.getQueryParameter("roomId")!! to u.getQueryParameter("text")!!; return Uri.parse("content://com.beeper.api/messages?messageId=1") }
    override fun getType(u: Uri) = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
class BeeperTest {
    private lateinit var b: FakeBeeper; private val dao get() = app.db.dao(); private val rec get() = app.recorder
    private val line = "jp.naver.line.android"
    private fun row(id: String, who: String, text: String, at: Long, type: String = "TEXT") = FakeBeeper.Row(id, who, text, at, who.isEmpty(), type)
    private fun chat(id: String, title: String, vararg r: FakeBeeper.Row, proto: String = "line", one: Boolean = true) = FakeBeeper.Chat(id, title, proto, one, rows = r.toMutableList()).also { b.chats += it }
    private fun sync() = runBlocking { app.beeper.sync() }
    private suspend fun texts(room: String) = dao.messagesOf(room).sortedBy { it.at }.map { (if (it.out) "我：" else "") + it.text }

    @Before fun up() { fakeKeystore(); ReplyHub.clear(); b = Robolectric.setupContentProvider(FakeBeeper::class.java, "com.beeper.api"); b.plug() }
    @After fun down() = shutdown(app.scope)

    @Test fun `自己打的字和以前的對話都進來，放進對的人`() = runBlocking {
        dao.upsertPeople(listOf(person("陳小明")))
        chat("!1", "陳小明", *(1..450).map { row("m$it", if (it % 3 == 0) "" else "陳小明", "第 $it 句", T0 + it * 60_000L) }.toTypedArray()); chat("!2", "Signal 的人", row("s1", "x", "嗨", T0), proto = "signal")
        sync(); val r = dao.rooms().single()
        assertEquals("p-陳小明", r.personId); assertEquals(450, dao.messagesOf(r.id).size); assertEquals(150, dao.messagesOf(r.id).count { it.out }); assertEquals("第 450 句", r.lastText); assertEquals(0, r.unread)
        assertEquals(mapOf(Platform.LINE to 1), app.beeper.state.value.rooms); assertEquals(setOf("signal"), app.beeper.state.value.other); assertEquals("", app.beeper.state.value.busy)
        val n = b.asked; sync(); assertEquals("沒有新訊息就不用再讀", n, b.asked)
    }

    @Test fun `通知先到、Beeper 後到，同一則不會變兩則`() = runBlocking {
        rec.record(line, styled(app, listOf(Triple("陳小明", "好", T0), Triple("陳小明", "傳送了照片", T0 + 5_000)), shortcut = "u1"), T0 + 5_000); val r = dao.rooms().single().id
        val c = chat("!1", "陳小明", row("a", "陳小明", "好", T0 - 700), row("b", "陳小明", "好", T0 + 2_000), row("p", "陳小明", "", T0 + 4_000, "IMAGE"), row("c", "", "收到", T0 + 9_000)); c.unread = 2
        sync(); assertEquals(1, dao.rooms().size); assertEquals(listOf("好", "好", "傳送了照片", "我：收到"), texts(r))
        // 反過來：Beeper 先到，通知才到
        c.rows += row("d", "陳小明", "晚點說", T0 + 60_000); sync(); rec.record(line, styled(app, listOf(Triple("陳小明", "晚點說", T0 + 63_000)), shortcut = "u1"), T0 + 63_000); sync()
        assertEquals(5, dao.messagesOf(r).size)
    }

    @Test fun `先接 Beeper、後來才有通知，也是同一間`() = runBlocking {
        chat("!1", "小美", row("a", "小美", "一", T0)); sync(); rec.record(line, styled(app, listOf(Triple("小美", "二", T0 + 600_000)), shortcut = "u1"), T0 + 600_000)
        assertEquals(listOf("一", "二"), texts(dao.rooms().single().id))
    }

    @Test fun `同名的兩個人不會混在一起`() = runBlocking {
        rec.record(line, styled(app, listOf(Triple("小美", "零", T0)), shortcut = "u1"), T0)
        chat("!1", "小美", row("a", "小美", "一", T0 + 600_000)); chat("!2", "小美", row("b", "小美", "二", T0 + 700_000)); sync()
        assertEquals(setOf(listOf("零"), listOf("一"), listOf("二")), dao.rooms().map { texts(it.id) }.toSet())
    }

    @Test fun `群組裡兩個人說一樣的話，不會記錯人`() = runBlocking {
        chat("!g", "三缺一", row("a", "阿德", "好", T0), row("b", "小明", "好", T0 + 1_000), one = false)
        rec.record(line, styled(app, listOf(Triple("小明", "好", T0 + 1_500)), group = "三缺一", shortcut = "g1"), T0 + 1_500); sync()
        assertEquals(listOf("阿德", "小明"), dao.messagesOf(dao.rooms().single().id).sortedBy { it.at }.map { it.sender })
    }

    @Test fun `隨時可以傳，送出的不會變兩則`() = runBlocking {
        val c = chat("!1", "小美", row("a", "小美", "一", T0)); sync(); val r = dao.rooms().single().id; assertTrue(app.beeper.linked(r))
        assertNull(app.beeper.send(r, "在嗎？&a=1")); rec.sent(r, "在嗎？&a=1"); assertEquals(listOf("!1" to "在嗎？&a=1"), b.sent)
        c.rows += row("z", "", "在嗎？&a=1", System.currentTimeMillis() + 900); sync(); assertEquals(2, dao.messagesOf(r).size)
        b.dead = true; assertTrue(app.beeper.send(r, "x")!!.contains("沒有送出"))
    }

    @Test fun `刪掉的不會又跑回來，新的還是會進來`() = runBlocking {
        val c = chat("!1", "小美", row("a", "小美", "一", T0), row("b", "小美", "二", T0 + 1_000)); sync(); val r = dao.rooms().single().id
        rec.deleteMessage(dao.messagesOf(r).first { it.text == "一" }.id, r); c.rows += row("c", "小美", "三", T0 + 2_000); sync(); assertEquals(listOf("二", "三"), texts(r))
        rec.deleteRoom(r); c.rows += row("d", "小美", "四", System.currentTimeMillis() + 5_000); sync(); assertEquals(listOf("四"), texts(dao.rooms().single().id))
    }

    @Test fun `出錯會說原因；關掉就不再讀`() = runBlocking {
        chat("!1", "小美", row("a", "小美", "一", T0)); b.dead = true; sync(); assertTrue(app.beeper.state.value.why.contains("打開 Beeper")); b.dead = false
        b.refuse = true; sync(); assertTrue(app.beeper.state.value.why.contains("重新允許")); b.refuse = false; sync(); assertEquals("", app.beeper.state.value.why)
        app.beeper.turnOff(); val n = b.asked; b.chats[0].rows += row("b", "小美", "二", T0 + 1); sync(); assertEquals(n, b.asked); assertEquals(1, dao.messages().size); assertFalse(app.beeper.linked(dao.rooms().single().id))
    }

    @Test fun `平台代號`() {
        assertEquals(listOf(Platform.LINE, Platform.DC, Platform.FB, Platform.IG, Platform.THREADS, Platform.WHATSAPP, Platform.SMS), listOf("line", "discordgo", "facebookgo", "instagramgo", "threads", "whatsapp", "gmessages").map(Beeper::platform))
        assertNull(Beeper.platform("linkedin")); assertEquals("[照片] 看這個", Beeper.body("IMAGE", "看這個", "", ""))
    }
}
