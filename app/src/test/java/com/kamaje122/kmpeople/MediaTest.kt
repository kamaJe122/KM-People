package com.kamaje122.kmpeople

import android.app.Notification
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.net.Uri
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.kamaje122.kmpeople.core.Beeper
import com.kamaje122.kmpeople.core.Media
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.data.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

fun png(color: Int, w: Int = 60, h: Int = 40): ByteArray = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
fun give(path: String, b: ByteArray): Uri = Uri.parse("content://other.app/$path").also { shadowOf(app.contentResolver).registerInputStreamSupplier(it) { b.inputStream() } }

@RunWith(RobolectricTestRunner::class)
class MediaTest {
    private val line = "jp.naver.line.android"; private val dao get() = app.db.dao(); private val rec get() = app.recorder; private val media get() = app.media
    private val red = png(0xFFFF0000.toInt()); private val blue = png(0xFF0000FF.toInt()); private val big = png(0xFFFF0000.toInt(), 600, 400)
    private fun files() = File(app.filesDir, "media").listFiles().orEmpty().map { it.name }

    /** (誰、文字、時間、圖) */
    private fun note(vararg l: List<Any?>, group: String? = null): Notification {
        val s = NotificationCompat.MessagingStyle(Person.Builder().setName("我").build()).setConversationTitle(group).setGroupConversation(group != null)
        l.forEach { (who, t, at, uri) -> s.addMessage(NotificationCompat.MessagingStyle.Message(t as String, at as Long, Person.Builder().setName(who as String).setKey("k-$who").build()).apply { if (uri != null) setData("image/png", uri as Uri) }) }
        return NotificationCompat.Builder(app, "messages").setSmallIcon(android.R.drawable.ic_dialog_email).setStyle(s).setCategory(Notification.CATEGORY_MESSAGE).setShortcutId("u1").build()
    }
    @Before fun up() { fakeKeystore(); ReplyHub.clear() }
    @After fun down() = shutdown(app.scope)

    @Test fun `通知裡的照片存下來；圖晚一點才來也補得上`() = runBlocking {
        val a = give("a", red); val b = give("b", blue)
        rec.record(line, note(listOf("小美", "小美傳送了照片", T0, null)), T0); assertEquals("", dao.messages().single().file)
        rec.record(line, note(listOf("小美", "小美傳送了照片", T0, a)), T0 + 900); val m = dao.messages().single(); assertTrue(media.file(m.file).readBytes().contentEquals(red))
        // 下一則通知會把舊的也再帶一次；第二張不能蓋掉第一張
        rec.record(line, note(listOf("小美", "小美傳送了照片", T0, a), listOf("小美", "小美傳送了照片", T0 + 8_000, b)), T0 + 8_000)
        assertEquals(2, dao.messages().map { it.file }.toSet().size); assertEquals(2, files().size)
        rec.record(line, plain(app, "阿德", "看這個", T0) { setStyle(NotificationCompat.BigPictureStyle().bigPicture(Bitmap.createBitmap(30, 30, Bitmap.Config.ARGB_8888))) }, T0)
        assertTrue(dao.messages().single { it.text == "看這個" }.file.endsWith(".jpg"))
        app.settings.update { it.copy(media = false) }; rec.record(line, note(listOf("小美", "小美傳送了照片", T0 + 99_000, a)), T0 + 99_000); assertEquals("", dao.messages().maxBy { it.at }.file)
    }

    @Test fun `刪掉訊息、刪掉聊天室、過期，檔案也跟著刪；還有人用就留著`() = runBlocking {
        val a = give("a", red); rec.record(line, note(listOf("小美", "［圖片］", T0, a)), T0); val r = dao.rooms().single().id
        val f = media.take(a)!!; assertEquals(1, rec.attach(r, listOf(f), true)); assertEquals(1, files().size); assertEquals("[照片]", dao.rooms().single().lastText)
        rec.deleteMessage(dao.messages().first().id, r); assertEquals(1, files().size); rec.deleteMessage(dao.messages().single().id, r); assertEquals(0, files().size)
        rec.attach(r, listOf(media.take(a)!!), false); rec.deleteRoom(r); assertEquals(0, files().size)
        rec.record(line, note(listOf("小美", "［圖片］", T0, a)), T0); app.settings.update { it.copy(keepDays = 30) }; rec.prune(T0 + 40 * 86_400_000L); assertEquals(0, files().size)
        media.take(a); media.sweep(emptySet()); assertEquals("剛選的先留著", 1, files().size); media.sweep(emptySet(), System.currentTimeMillis() + 7_200_000); assertEquals(0, files().size)
    }

    @Test fun `不收指到自己檔案的網址；檔名和類型`() {
        assertNull(media.take(Uri.parse("content://${app.packageName}.fileprovider/media/x"))); assertNull(media.take(Uri.fromFile(File(app.filesDir, "x")))); assertNull(media.take(give("empty", ByteArray(0)))); assertEquals(0, files().size)
        val s = media.take(give("doc", "%PDF".toByteArray()), "application/x-unknown")!!; assertTrue(s.file.endsWith(".bin")); assertEquals("[檔案]", Media.text(s))
        assertEquals(listOf("照片", "照片", "照片", "照片", "影片", "檔案", null, null, null), listOf("[照片] 看", "小美傳送了照片", "📷 相片", "Mia sent you a photo", "傳送了一段影片", "[檔案] 報價.pdf", "照片好讚", "你的檔案我看了", "明天幾點").map(Media::kindOf))
        assertEquals(listOf("看", "", "嗨"), listOf("[照片] 看", "小美傳送了照片", "嗨").map(Media::caption))
    }

    @Test fun `Beeper 的照片從它的通知補上，不會放錯人`() = runBlocking {
        val b = Robolectric.setupContentProvider(FakeBeeper::class.java, "com.beeper.api"); b.plug()
        fun pic(id: String, who: String, at: Long) = FakeBeeper.Row(id, who, "", at, type = "IMAGE")
        val now = System.currentTimeMillis() - 60_000
        b.chats += FakeBeeper.Chat("!1", "小美", "line", rows = mutableListOf(pic("a", "小美", now), pic("a2", "小美", now + 9_000))); b.chats += FakeBeeper.Chat("!g", "三缺一", "line", false, rows = mutableListOf(pic("g", "阿德", now)))
        // 同名的兩個人同時傳照片：分不出來就不放
        b.chats += FakeBeeper.Chat("!3", "同名", "line", rows = mutableListOf(pic("s", "同名", now))); b.chats += FakeBeeper.Chat("!4", "同名", "instagramgo", rows = mutableListOf(pic("t", "同名", now)))
        @Suppress("DEPRECATION") fun post(n: Notification) = app.beeper.pictures(StatusBarNotification(Beeper.PKG, Beeper.PKG, 1, null, 1, 1, 0, n, UserHandle.getUserHandleForUid(1), now))
        // 通知先到，對話還沒讀進來
        post(note(listOf("小美", "Photo", now + 200, give("s", red)))); post(note(listOf("阿德", "Photo", now + 100, give("g", blue)), group = "三缺一")); post(note(listOf("同名", "Photo", now, give("x", blue))))
        Thread.sleep(400); app.beeper.sync()
        suspend fun file(id: String) = dao.messages().single { it.uniq == Beeper.PREFIX + id }.file
        val small = file("a"); assertTrue(media.file(small).readBytes().contentEquals(red)); assertEquals("", file("a2")); assertTrue(media.file(file("g")).readBytes().contentEquals(blue)); assertEquals(listOf("", ""), listOf(file("s"), file("t")))
        // 同一張又來一次比較大的，換成大的
        post(note(listOf("小美", "Photo", now + 200, give("b", big)))); Thread.sleep(400); app.beeper.sync(); assertNotEquals(small, file("a")); assertFalse(small in files())
    }

    @Test fun `舊版的資料庫升級，對話都還在`() = runBlocking {
        val name = "old.db"; val f = app.getDatabasePath(name).apply { parentFile!!.mkdirs() }
        val o = org.json.JSONObject(File("schemas/com.kamaje122.kmpeople.data.AppDatabase/1.json").readText()).getJSONObject("database"); val e = o.getJSONArray("entities")
        SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
            for (i in 0 until e.length()) {
                val t = e.getJSONObject(i)
                fun sql(x: org.json.JSONObject) = db.execSQL(x.getString("createSql").replace("\${TABLE_NAME}", t.getString("tableName")))
                sql(t)
                t.optJSONArray("indices")?.let { a -> for (k in 0 until a.length()) sql(a.getJSONObject(k)) }
            }
            o.getJSONArray("setupQueries").let { q -> (0 until q.length()).forEach { db.execSQL(q.getString(it)) } }
            db.execSQL("INSERT INTO messages (roomId, sender, text, at, out, kind, uniq) VALUES ('r', '小美', '舊的', 5, 0, 0, 'u')"); db.version = 1
        }
        val db = androidx.room.Room.databaseBuilder(app, AppDatabase::class.java, name).build(); val m = db.dao().messages().single(); db.close(); assertEquals("舊的" to "", m.text to m.file)
    }
}
