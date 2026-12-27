package com.kamaje122.kmpeople.core

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.kamaje122.kmpeople.KmApp
import com.kamaje122.kmpeople.data.Platform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/** Beeper 裡的一個聊天室 */
data class BeeChat(val id: String, val title: String, val platform: Platform, val group: Boolean, val at: Long, val unread: Int)
data class BeeMessage(val id: String, val sender: String, val text: String, val at: Long, val out: Boolean)

/** [rooms]：每個平台接上了幾個聊天室。[other]：Beeper 有、但本 App 不認得的平台代號。 */
data class BeeState(val busy: String = "", val why: String = "", val rooms: Map<Platform, Int> = emptyMap(), val other: Set<String> = emptySet(), val at: Long = 0)

/**
 * 完整對話：使用者在 Beeper 登入自己的帳號，這裡透過 Beeper 公開的介面（ContentProvider）讀對話、傳訊息。
 * 本 App 不碰任何平台的帳號密碼。文件：developers.beeper.com/android/content-providers
 */
class Beeper(private val app: KmApp) {
    private val prefs = app.getSharedPreferences("km_beeper", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(BeeState()); val state: StateFlow<BeeState> = _state
    /** 接上 Beeper、隨時可以直接傳訊息的聊天室（本 App 的代號） */
    private val _links = MutableStateFlow<Set<String>>(emptySet()); val links: StateFlow<Set<String>> = _links
    private val lock = Mutex(); private val again = AtomicBoolean(); private val wake = AtomicBoolean()
    /** 聊天室有動靜，但訊息還沒寫進來：多看幾次 */
    private val retry = HashMap<String, Int>()
    private var observer: ContentObserver? = null

    val on: Boolean get() = app.settings.current.beeper && allowed(app)

    init { refreshLinks() }

    private fun refreshLinks() { _links.value = if (!app.settings.current.beeper) emptySet() else prefs.all.keys.filter { it.startsWith("b|") }.mapTo(HashSet()) { it.drop(2) } }
    fun linked(room: String) = room in _links.value

    fun turnOn() { app.settings.update { it.copy(beeper = true) }; refreshLinks(); watch() }

    /** 已經讀進來的對話留著，只是不再更新。 */
    fun turnOff() {
        app.settings.update { it.copy(beeper = false) }
        observer?.let { app.contentResolver.unregisterContentObserver(it) }; observer = null
        refreshLinks(); _state.value = BeeState()
    }

    /** 清空手機資料時用：連「哪一間對哪一間」都忘掉 */
    fun wipe() { turnOff(); prefs.edit().clear().apply(); retry.clear(); synchronized(pics) { pics.clear() } }

    /** App 在背景時，靠 Beeper 說「有變動」和各平台的通知來更新。 */
    fun watch() {
        if (!on || observer != null) return
        val o = object : ContentObserver(null) { override fun onChange(selfChange: Boolean) = poke(300) }
        if (runCatching { app.contentResolver.registerContentObserver(CHATS, true, o) }.isSuccess) observer = o
    }

    /** 好像有新訊息：等一下再看，一連串的通知只看一次。 */
    fun poke(ms: Long = 2_500) {
        if (!on || !wake.compareAndSet(false, true)) return
        app.scope.launch { try { delay(ms) } finally { wake.set(false) }; sync() }
    }

    /** 把 Beeper 的對話併進來。同時只跑一個；跑的時候又有人叫，結束後會再看一次。 */
    suspend fun sync() = withContext(Dispatchers.IO) {
        if (!on) return@withContext
        again.set(true)
        while (again.get() && lock.tryLock()) {
            again.set(false)
            try { pass(); placePictures(); _state.value = _state.value.copy(busy = "", why = "", at = System.currentTimeMillis()) }
            catch (e: CancellationException) { _state.value = _state.value.copy(busy = ""); throw e }
            catch (_: SecurityException) { fail("Beeper 不讓 KM 人脈讀取，請重新允許一次") }
            catch (e: NoAnswer) { fail("Beeper 沒有回應。請打開 Beeper 一次，確認已經登入") }
            catch (e: Exception) { fail("讀取 Beeper 時出錯（${e.javaClass.simpleName}）") }
            finally { lock.unlock() }
        }
    }

    // ── 照片：介面只給代號，但 Beeper 的通知裡有真的圖 ──
    private class Pic(val sender: String, val conversation: String, val at: Long, val files: MutableList<Stored> = mutableListOf(), var tries: Int = 0)
    private val pics = LinkedHashMap<String, Pic>()

    fun pictures(sbn: StatusBarNotification) {
        if (!on || !app.settings.current.media) return
        val n = sbn.notification
        app.scope.launch {
            val s = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull() ?: return@launch
            val conv = s.conversationTitle?.toString()?.trim().orEmpty()
            for (m in s.messages) {
                val uri = m.dataUri ?: continue; val who = m.person?.name?.toString()?.trim().orEmpty(); if (who.isEmpty()) continue
                val p = synchronized(pics) { pics.getOrPut("$who|$conv|${m.timestamp}") { Pic(who, conv, m.timestamp) }.also { while (pics.size > 60) pics.remove(pics.keys.first()) } }
                // 每次有新訊息，舊的圖也會跟著再來一次；拿兩次就夠了
                if (p.tries >= 2) continue
                p.tries++; app.media.take(uri, m.dataMimeType)?.let { f -> synchronized(pics) { if (p.files.none { it.file == f.file }) p.files += f } }
            }
            placePictures()
        }
    }

    private suspend fun placePictures() {
        val old = System.currentTimeMillis() - 1_800_000
        for (p in synchronized(pics) { pics.values.filter { it.files.isNotEmpty() } }) for (f in synchronized(pics) { p.files.toList() })
            if (!app.recorder.beeperPicture(p.sender, p.conversation, p.at, f) || p.at < old) synchronized(pics) { p.files.remove(f) }
    }

    private fun fail(why: String) { _state.value = _state.value.copy(busy = "", why = why) }

    private suspend fun pass() {
        val s = app.settings.current; val other = HashSet<String>()
        val all = chats(other); _state.value = _state.value.copy(rooms = all.groupingBy { it.platform }.eachCount(), other = other)
        val use = all.filter { it.platform.id !in s.off && (!it.group || s.groups) }.sortedByDescending { it.at }
        // 名字在 Beeper 裡就重複的，不能靠名字去對
        val names = use.groupingBy { Triple(it.platform, it.group, it.title) }.eachCount()
        for (c in use) {
            if (!on) return
            val last = prefs.getLong("t|${c.id}", 0)
            if (c.at <= last) { room(c.id)?.takeIf { c.unread == 0 }?.let { app.recorder.seenElsewhere(it) }; continue }
            if (last == 0L) _state.value = _state.value.copy(busy = "正在讀 ${c.platform.label}：${c.title}")
            val room = app.recorder.linkBeeper(c, room(c.id), names[Triple(c.platform, c.group, c.title)] == 1) { linked(it) }
            prefs.edit().putString("r|${c.id}", room).putString("b|$room", c.id).apply(); _links.value += room
            var offset = 0; var newest = 0L
            while (true) {
                val (rows, raw) = messages(c, offset); newest = maxOf(newest, rows.maxOfOrNull { it.at } ?: 0)
                merge(c, room, rows); offset += raw
                // 第一次只先拿最新一頁，讓每個人都先有東西看；更早的後面再補
                if (last == 0L) { prefs.edit().putInt("h|${c.id}", if (raw < PAGE) -1 else offset).apply(); break }
                if (raw < PAGE || rows.isNotEmpty() && rows.minOf { it.at } < last - OVERLAP) break
            }
            val tries = retry[c.id] ?: 0
            if (newest >= c.at - 1_000 || tries >= 3) { retry.remove(c.id); prefs.edit().putLong("t|${c.id}", c.at).apply() } else retry[c.id] = tries + 1
        }
        history(use)
    }

    /** 一間一間往前補。中斷了，下次從上次的地方繼續。 */
    private suspend fun history(use: List<BeeChat>) {
        val from = keepFrom()
        for (c in use) {
            var offset = prefs.getInt("h|${c.id}", -1); val room = room(c.id) ?: continue
            while (offset >= 0) {
                if (!on || again.get()) return
                _state.value = _state.value.copy(busy = "正在補以前的對話：${c.title}")
                val (rows, raw) = messages(c, offset); merge(c, room, rows); offset += raw
                // 熱鬧的群組可能有幾十萬則，只補最近的
                if (raw < PAGE || (c.group && offset >= GROUP_MAX) || (from > 0 && rows.isNotEmpty() && rows.maxOf { it.at } < from)) offset = -1
                prefs.edit().putInt("h|${c.id}", offset).apply()
            }
        }
    }

    private suspend fun merge(c: BeeChat, room: String, rows: List<BeeMessage>) {
        val gone = prefs.getStringSet("gone", emptySet())!!; val from = maxOf(keepFrom(), prefs.getLong("f|$room", 0))
        app.recorder.mergeBeeper(room, c, rows.filter { it.at > from && it.id !in gone })
    }

    private fun keepFrom() = app.settings.current.keepDays.let { if (it > 0) System.currentTimeMillis() - it * 86_400_000L else 0L }
    private fun room(bee: String): String? = prefs.getString("r|$bee", null)

    // ── 使用者在這裡刪掉的，不要又讀回來 ──
    @Synchronized fun deletedMessage(uniq: String) { if (uniq.startsWith(PREFIX)) prefs.edit().putStringSet("gone", prefs.getStringSet("gone", emptySet())!! + uniq.removePrefix(PREFIX)).apply() }
    fun deletedRoom(room: String) { prefs.getString("b|$room", null)?.let { prefs.edit().putLong("f|$room", System.currentTimeMillis()).putInt("h|$it", -1).apply() } }

    /** @return 錯誤訊息；null 表示 Beeper 收下了 */
    suspend fun send(room: String, text: String): String? = withContext(Dispatchers.IO) {
        val bee = prefs.getString("b|$room", null) ?: return@withContext "這個聊天室沒有接上 Beeper"
        val uri = MESSAGES.buildUpon().appendQueryParameter("roomId", bee).appendQueryParameter("text", text).build()
        try { if (app.contentResolver.insert(uri, ContentValues()) != null) null else "Beeper 沒有送出，請打開 Beeper 看看" }
        catch (_: SecurityException) { "Beeper 不讓 KM 人脈傳訊息，請到設定重新允許" } catch (e: Exception) { "Beeper 沒有送出（${e.javaClass.simpleName}）" }
    }

    // ── 讀 Beeper ──
    private class NoAnswer : Exception()
    private fun query(u: Uri, f: (Cursor) -> Unit): Int { val c = app.contentResolver.query(u, null, null, null, null) ?: throw NoAnswer(); return c.use { while (it.moveToNext()) f(it); it.count } }
    private fun Cursor.text(n: String): String = getColumnIndex(n).let { if (it < 0) "" else getString(it).orEmpty() }
    private fun Cursor.num(n: String): Long = getColumnIndex(n).let { if (it < 0) 0 else getLong(it) }

    private fun chats(other: MutableSet<String>): List<BeeChat> {
        val out = LinkedHashMap<String, BeeChat>(); var offset = 0
        while (true) {
            val n = query(CHATS.buildUpon().appendQueryParameter("limit", "$PAGE").appendQueryParameter("offset", "$offset").build()) { c ->
                val proto = c.text("protocol"); val p = platform(proto); val id = c.text("roomId")
                if (p == null) { if (proto.isNotEmpty()) other += proto } else if (id.isNotEmpty()) out[id] = BeeChat(id, c.text("title").trim().ifEmpty { "（沒有名稱）" }, p, c.num("oneToOne") != 1L, c.num("timestamp"), c.num("unreadCount").toInt())
            }
            offset += n; if (n < PAGE) return out.values.toList()
        }
    }

    /** 新的在前面。@return 看得懂的訊息，以及 Beeper 實際給了幾列（翻頁要用這個算） */
    private fun messages(c: BeeChat, offset: Int): Pair<List<BeeMessage>, Int> {
        val out = ArrayList<BeeMessage>()
        val n = query(MESSAGES.buildUpon().appendQueryParameter("roomIds", c.id).appendQueryParameter("limit", "$PAGE").appendQueryParameter("offset", "$offset").build()) { x ->
            val id = x.text("originalId"); if (id.isEmpty() || x.num("isDeleted") == 1L) return@query
            val text = body(x.text("type"), x.text("text_content"), x.text("image_path"), x.text("video_path")); if (text.isEmpty()) return@query
            val mine = x.num("isSentByMe") == 1L
            out += BeeMessage(id, if (mine) "" else x.text("displayName").ifEmpty { c.title }, text, x.num("timestamp"), mine)
        }
        return out to n
    }

    companion object {
        const val PKG = "com.beeper.android"
        const val READ = "com.beeper.android.permission.READ_PERMISSION"
        const val SEND = "com.beeper.android.permission.SEND_PERMISSION"
        /** 從 Beeper 來的訊息，資料庫裡的識別碼用這個開頭 */
        const val PREFIX = "bp|"
        private val CHATS = Uri.parse("content://com.beeper.api/chats")
        private val MESSAGES = Uri.parse("content://com.beeper.api/messages")
        const val PAGE = 200
        private const val GROUP_MAX = 1_000
        private const val OVERLAP = 600_000L

        fun installed(c: Context) = runCatching { c.packageManager.getPackageInfo(PKG, 0) }.isSuccess
        fun allowed(c: Context) = listOf(READ, SEND).all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

        /** Beeper 給的是內部代號，例如 discordgo、facebookgo */
        fun platform(proto: String): Platform? = proto.lowercase().removePrefix("local-").let { p ->
            when {
                p == "line" || p.startsWith("line-") || p == "linego" -> Platform.LINE
                p.startsWith("discord") -> Platform.DC
                p.startsWith("facebook") || p.startsWith("messenger") || p == "meta" -> Platform.FB
                p.startsWith("instagram") -> Platform.IG
                p.startsWith("threads") -> Platform.THREADS
                p.startsWith("whatsapp") -> Platform.WHATSAPP
                p.startsWith("gmessages") || p.startsWith("googlemessages") || p.startsWith("androidsms") || p.startsWith("android-sms") || p == "sms" || p == "rcs" -> Platform.SMS
                else -> null
            }
        }

        /** 照片只給代號、讀不到圖，先寫文字；圖從通知來，見 [pictures] */
        fun body(type: String, text: String, image: String, video: String): String {
            val t = type.uppercase()
            val tag = when {
                "STICKER" in t -> "[貼圖]"; "VIDEO" in t || video.isNotEmpty() -> "[影片]"; "IMAGE" in t || "GIF" in t || image.isNotEmpty() -> "[照片]"
                "VOICE" in t || "AUDIO" in t -> "[語音訊息]"; "FILE" in t -> "[檔案]"; "LOCATION" in t -> "[位置]"; else -> ""
            }
            return listOf(tag, text.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        }
    }
}
