package com.kamaje122.kmpeople.core

import android.service.notification.StatusBarNotification
import android.util.Log
import com.kamaje122.kmpeople.KmApp
import com.kamaje122.kmpeople.data.ChatRoom
import com.kamaje122.kmpeople.data.Message
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.notify.NotificationParser
import com.kamaje122.kmpeople.notify.Parsed
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest

/** 通知檢查頁的一行；只放在記憶體，關掉 App 就沒了。 */
data class Trace(val at: Long, val platform: Platform, val title: String, val result: String, val ok: Boolean, val styled: Boolean = false)

/** 把通知變成聊天紀錄。全部排隊依序處理，才不會重複記或漏記。 */
class Recorder(private val app: KmApp) {
    private class Job(val pkg: String, val n: android.app.Notification, val at: Long)
    private val queue = Channel<Job>(Channel.UNLIMITED)
    private val lock = Mutex()
    private val _traces = MutableStateFlow<List<Trace>>(emptyList())
    val traces: StateFlow<List<Trace>> = _traces
    private val dao get() = app.db.dao()

    init {
        app.scope.launch {
            for (j in queue) runCatching { record(j.pkg, j.n, j.at) }.onFailure { Log.w("KmPeople", "記錄通知失敗：" + it.javaClass.simpleName) }
        }
    }

    fun accept(sbn: StatusBarNotification) {
        if (Platform.ofPackage(sbn.packageName) != null) queue.trySend(Job(sbn.packageName, sbn.notification, sbn.postTime))
    }

    /** 在原本的 App 裡看過了：紅點跟著清掉。 */
    fun seen(sbn: StatusBarNotification) {
        if (Platform.ofPackage(sbn.packageName) == null) return
        val r = NotificationParser.parse(sbn.packageName, sbn.notification, sbn.postTime) as? Parsed.Chat ?: return
        app.scope.launch { lock.withLock { find(r)?.let { if (it.unread > 0) dao.upsertRoom(it.copy(unread = 0)) } } }
    }

    suspend fun record(pkg: String, n: android.app.Notification, postTime: Long): Int = lock.withLock {
        val platform = Platform.ofPackage(pkg) ?: return@withLock 0
        val s = app.settings.current
        val title = n.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
        val r = when {
            platform.id in s.off -> Parsed.Skip("設定裡關掉了 ${platform.label}")
            else -> NotificationParser.parse(pkg, n, postTime)
        }
        if (r is Parsed.Skip) { trace(Trace(postTime, platform, title, r.reason, false)); return@withLock 0 }
        r as Parsed.Chat
        if (r.isGroup && !s.groups) { trace(Trace(postTime, platform, r.name, "設定裡關掉了群組", false)); return@withLock 0 }
        if (r.activity && !s.activity) { trace(Trace(postTime, platform, r.name, "設定裡關掉了貼文互動", false)); return@withLock 0 }

        var room = find(r) ?: link(ChatRoom(roomId(platform, r.rawKey), platform.id, r.name, r.isGroup, firstAt = r.messages.first().at), dao.people())
        room = room.copy(name = r.name)
        val recent = dao.recent(room.id, 60).filter { !it.uniq.startsWith(ATTACHED) }.toMutableList(); val bee = app.beeper.linked(room.id)
        var added = 0; var incoming = 0; val claimed = HashSet<Long>()
        dao.upsertRoom(room)
        for (m in r.messages) {
            val sender = if (m.out) "" else m.sender.ifEmpty { r.name }
            // 從本 App 送出的回覆，原本的 App 會再放進通知一次；時間差幾秒，不要記兩遍
            // 有接 Beeper 的聊天室也放寬：同一則在兩邊的時間會差一點，漏掉的 Beeper 會補
            val near = if (m.out || bee) 120_000L else 1_500L
            val pic = s.media && (m.uri != null || m.picture != null); fun Message.off() = kotlin.math.abs(at - m.at)
            // 放寬時間時，一則只能抵一則：兩分鐘內回兩次「好的」是兩則
            fun free(o: Message) = near <= 1_500 || o.id !in claimed
            // 圖常常慢一步：先來一則只有字的，過一會兒同一則才補上圖
            val same = recent.filter { o -> free(o) && o.out == m.out && (o.out || o.sender == sender) && (o.text == m.text || bee && sameMedia(o.text, m.text)) && (o.off() <= near || pic && o.file.isEmpty() && Media.kindOf(m.text) != null && o.off() <= 30_000) }
            same.minByOrNull { it.off() }?.let { claimed += it.id }
            var got: Stored? = null
            if (!pic) { if (same.isNotEmpty()) continue }
            else {
                if (same.any { it.off() <= 1_500 && it.file.isNotEmpty() }) continue
                got = if (m.uri != null) app.media.take(m.uri, m.mime) else app.media.take(m.picture!!)
                if (got != null && same.any { it.file == got.file }) continue
                val hit = same.filter { it.file.isEmpty() }.minByOrNull { it.off() }
                if (hit != null) { if (got != null) { dao.setFile(hit.id, got.file, got.label); recent[recent.indexOf(hit)] = hit.copy(file = got.file) }; continue }
                if (got == null && same.isNotEmpty()) continue
            }
            val id = dao.insert(Message(roomId = room.id, sender = sender, text = m.text, at = m.at, out = m.out, kind = if (m.call) Message.KIND_CALL else if (r.activity) Message.KIND_ACTIVITY else Message.KIND_CHAT, uniq = hash("${room.id}|${m.at}|$sender|${m.text}"), file = got?.file.orEmpty(), fileName = got?.label.orEmpty()))
            if (id > 0) { added++; if (!m.out) incoming++; if (m.at >= room.lastAt) room = room.copy(lastAt = m.at, lastText = preview(r, sender, m.text), lastOut = m.out) }
        }
        val watching = incoming > 0 && isOpen(room)
        dao.upsertRoom(room.copy(unread = if (watching) 0 else room.unread + incoming))
        ReplyHub.remember(room.id, n, r.activity, platform, room.name)
        if (incoming > 0 && !watching && !r.activity) r.messages.last { !it.out }.let { app.alerts.message(room, it.sender, it.text) }
        if (!r.isGroup || Avatars.load(app, room.id) == null) Avatars.fromNotification(app, room.id, n)
        val who = room.personId?.let { dao.person(it)?.name }
        trace(Trace(postTime, platform, r.name, (if (added > 0) "記下 $added 則" else "之前記過了") + (if (who != null) " → $who" else if (r.isGroup) "（群組）" else " → 還不知道是誰"), true, r.styled))
        added
    }

    private fun preview(r: Parsed.Chat, sender: String, text: String) = if (r.isGroup && sender.isNotEmpty() && sender != r.name) "$sender：$text" else text

    /** 目前正開在畫面上的聊天室（人的代號或聊天室代號） */
    @Volatile var watching: String = ""
    private fun isOpen(r: ChatRoom) = watching.isNotEmpty() && (watching == r.personId || watching == r.id)

    /** 找出這則通知屬於哪個聊天室。同一個人有時候帶代號、有時候只有名字。 */
    private suspend fun find(r: Parsed.Chat): ChatRoom? {
        val id = roomId(r.platform, r.rawKey)
        dao.room(id)?.let { return it }
        if (r.activity) return null
        val same = dao.rooms().filter { it.platform == r.platform.id && it.isGroup == r.isGroup && !isActivity(it) }
        same.firstOrNull { it.alias == id }?.let { return it }
        // 只有名字：同名的剛好一間才算，兩間以上就分不出來，另開一間
        if (r.rawKey == r.name) return same.filter { it.name == r.name }.singleOrNull()
        // 有代號：接手那間「只有名字」的，但一間只能被接手一次，不然兩個同名的人會混在一起
        return same.firstOrNull { it.id == roomId(r.platform, r.name) && it.alias.isEmpty() }?.copy(alias = id)
    }


    private fun link(room: ChatRoom, people: List<Person>): ChatRoom {
        if (room.isGroup || room.noAuto || room.personId != null || !app.settings.current.autoMatch) return room
        val m = Matcher.match(Platform.of(room.platform)!!, room.name, room.name, people)
        return if (m.auto == null) room else room.copy(personId = m.auto, autoLinked = !m.sure)
    }

    /** 通訊錄更新後，把還不知道是誰的聊天室再認一次。 */
    suspend fun rematch() = lock.withLock {
        val people = dao.people()
        dao.rooms().forEach { r -> val n = link(r, people); if (n != r) dao.upsertRoom(n) }
    }

    /** 使用者指定「這個人就是他」。 */
    suspend fun assign(room: String, person: String) = edit(room) { it.copy(personId = person, autoLinked = false, noAuto = false) }
    /** 自動配對正確 */
    suspend fun confirm(room: String) = edit(room) { it.copy(autoLinked = false) }
    /** 不是他：拆開，之後也不要再自動配 */
    suspend fun detach(room: String) = edit(room) { it.copy(personId = null, autoLinked = false, noAuto = true) }
    suspend fun read(rooms: List<String>) = lock.withLock { rooms.forEach { id -> dao.room(id)?.let { if (it.unread > 0) dao.upsertRoom(it.copy(unread = 0)) } } }
    suspend fun edit(room: String, f: (ChatRoom) -> ChatRoom) { lock.withLock { dao.room(room)?.let { dao.upsertRoom(f(it)) } } }

    /** 從本 App 送出的回覆 */
    suspend fun sent(room: String, text: String) = lock.withLock {
        val r = dao.room(room) ?: return@withLock
        val at = System.currentTimeMillis()
        dao.insert(Message(roomId = room, sender = "", text = text, at = at, out = true, uniq = hash("$room|$at||$text")))
        dao.upsertRoom(r.copy(lastAt = maxOf(at, r.lastAt), lastText = text, lastOut = true, unread = 0))
    }

    /** @param key 要打開的聊天室（人或聊天室代號） @param same 之前就有的 @param old 超過保留期限、沒有放進來的 */
    data class Imported(val key: String, val added: Int, val same: Int, val old: Int)

    /**
     * 把 LINE 匯出檔併進聊天室。通知已經記過的不會重複，同一個檔案匯入兩次也不會。
     * @param me 我在 LINE 的名字；空字串代表裡面沒有我說的話
     */
    suspend fun importLine(chat: LineChat, me: String, now: Long = System.currentTimeMillis()): Imported = lock.withLock {
        val p = Platform.LINE; val group = (chat.senders - me).size > 1
        val found = dao.rooms().filter { it.platform == p.id && it.name == chat.name && !isActivity(it) }.let { l -> l.singleOrNull() ?: l.filter { it.isGroup == group }.singleOrNull() }
        val room = link(found ?: dao.room(roomId(p, chat.name)) ?: ChatRoom(roomId(p, chat.name), p.id, chat.name, group, firstAt = chat.lines.first().minute), dao.people())
        val from = app.settings.current.keepDays.let { if (it > 0) now - it * 86_400_000L else 0L }
        val (keep, old) = chat.lines.partition { it.minute >= from }

        // 已經有的訊息用「內容＋是不是我」分組，配到一則就拿掉一則，連說兩次「好」才不會少一則
        val have = dao.messagesOf(room.id).filter { it.kind == Message.KIND_CHAT }.groupByTo(HashMap()) { it.out to it.text }
        val media = have.values.flatten().filter { m -> Media.kindOf(m.text) != null }.toMutableList()
        val nth = HashMap<String, Int>(); val inMinute = HashMap<Long, Int>(); val fresh = ArrayList<Message>()
        for (l in keep) {
            val out = l.sender == me; val sender = if (out) "" else l.sender
            val key = "line-file|${room.id}|${l.minute}|$sender|${l.text}"; val n = nth.merge(key, 1, Int::plus)!!; val i = inMinute.merge(l.minute, 1, Int::plus)!!
            // 檔案只到分鐘，通知是收到的時間，前後可能差一分鐘
            fun Message.near() = at >= l.minute - 60_000 && at < l.minute + 120_000
            val same = have[out to l.text]; val hit = same?.filter { it.near() }?.minByOrNull { kotlin.math.abs(it.at - l.minute) }
            if (hit != null) { same.remove(hit); continue }
            // 同一張照片，通知寫「傳送了照片」，檔案寫「[照片]」
            val pic = Media.TAGS[l.text]?.let { w -> media.firstOrNull { it.out == out && Media.kindOf(it.text) == w && it.near() } }
            if (pic != null) { media.remove(pic); continue }
            fresh += Message(roomId = room.id, sender = sender, text = l.text, at = l.minute + minOf(i * 100L, 59_900L), out = out, uniq = hash("$key|$n"))
        }
        dao.upsertRoom(room)
        val added = fresh.chunked(500).sumOf { c -> dao.insertAll(c).count { it > 0 } }
        dao.upsertRoom(room.copy(firstAt = minOf(room.firstAt, chat.lines.first().minute))); refreshLast(room.id)
        Imported(room.personId ?: room.id, added, keep.size - added, old.size)
    }

    // ── 平台的下載檔 ──

    /** 哪幾個名字認得：已經有那間聊天室，或通訊錄剛好對到一個人 */
    suspend fun known(l: List<Pair<Platform, String>>): Set<Pair<Platform, String>> {
        val rooms = dao.rooms().filter { !it.isGroup }.mapTo(HashSet()) { it.platform to it.name }; val people = dao.people()
        return l.filterTo(HashSet()) { (p, n) -> (p.id to n) in rooms || Matcher.match(p, n, n, people).auto != null }
    }

    /**
     * 把下載檔的一段對話併進聊天室。已經有的不重複；原本只寫「[照片]」的，把圖補上。
     * @param unique 下載檔裡沒有第二個同名的 @param tell 搬到哪了
     */
    suspend fun importPack(t: PackThread, name: String, me: String, unique: Boolean, stop: () -> Boolean, now: Long = System.currentTimeMillis(), tell: (Packed) -> Unit = {}): Packed {
        val p = t.platform!!; val from = app.settings.current.keepDays.let { if (it > 0) now - it * 86_400_000L else 0L }
        val (keep, old) = t.read().partition { it.at >= from }; if (keep.isEmpty()) return Packed(old = old.size)
        val room = lock.withLock {
            val rooms = dao.rooms(); val same = rooms.filter { it.platform == p.id && it.isGroup == t.group && it.name == name && !isActivity(it) }
            val own = roomId(p, "pack:${t.key}"); val plain = roomId(p, name)
            val r = rooms.firstOrNull { it.id == own } ?: (if (unique) same.singleOrNull() else null)
                ?: link(ChatRoom(if (unique && same.isEmpty() && rooms.none { it.id == plain }) plain else own, p.id, name, t.group, firstAt = keep.first().at, lastAt = keep.last().at), if (unique) dao.people() else emptyList())
            dao.upsertRoom(r.copy(firstAt = minOf(r.firstAt, keep.first().at))); r.id
        }
        val left = dao.messagesOf(room).filter { it.kind == Message.KIND_CHAT && !it.uniq.startsWith(ATTACHED) }.sortedBy { it.at }.toMutableList()
        val hits = pair(keep, me, t.coarse, left)
        var sum = Packed(chats = 1, old = old.size); val nth = HashMap<String, Int>(); val inMinute = HashMap<Long, Int>(); val batch = ArrayList<Message>()
        suspend fun flush() { if (batch.isNotEmpty()) { val n = lock.withLock { dao.insertAll(batch).count { it > 0 } }; sum = sum.copy(added = sum.added + n); batch.clear() }; tell(sum) }
        try {
            for ((i, l) in keep.withIndex()) {
                if (stop()) break
                val out = l.sender == me; val sender = if (out) "" else l.sender.ifEmpty { if (t.group) "" else name }
                val k = "pack|$room|${l.at}|$sender|${l.kind}|${l.text}"; val n = nth.merge(k, 1, Int::plus)!!; val pos = inMinute.merge(l.at, 1, Int::plus)!!
                val hit = hits[i]; if (hit != null && (l.file == null || hit.file.isNotEmpty())) continue
                var f: Stored? = null
                if (l.file != null) {
                    if (app.media.free < Packs.FREE / 2 + l.file.size) throw Packs.Full()
                    // 語音有時候用 mp4 的副檔名，照樣當成語音
                    val label = if (l.kind == "[語音訊息]") l.file.name.replace(Regex("\\.mp4$", RegexOption.IGNORE_CASE), ".m4a") else l.file.name
                    f = try { l.file.open().use { app.media.take(it, label) } } catch (_: java.io.IOException) { null }
                    if (f != null && l.kind != "[檔案]") f = f.copy(label = "")
                }
                if (l.kind.isNotEmpty()) sum = if (f == null) sum.copy(lost = sum.lost + 1) else sum.copy(files = sum.files + 1)
                if (hit != null) { if (f != null) { lock.withLock { dao.setFile(hit.id, f.file, f.label) }; sum = sum.copy(filled = sum.filled + 1) } }
                else {
                    val text = if (l.kind.isEmpty()) l.text else listOf(if (f != null && l.kind == "[檔案]") Media.text(f) else l.kind, l.text).filter { it.isNotEmpty() }.joinToString(" ")
                    batch += Message(roomId = room, sender = sender, text = text, at = if (t.coarse) l.at + minOf((pos - 1) * 100L, 59_900L) else l.at, out = out, uniq = hash("$k|$n"), file = f?.file.orEmpty(), fileName = f?.label.orEmpty())
                }
                if (batch.size >= 200 || f != null && i % 10 == 0) flush()
            }
        } finally { kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { flush(); lock.withLock { refreshLast(room) } } }
        return sum
    }

    /**
     * 下載檔的每一則，對到已經記過的哪一則。一則只能被對一次。
     * 先對時間幾乎一樣的，剩下的才放寬，免得把這一張圖補到下一張的位置。
     */
    private fun pair(l: List<PackLine>, me: String, coarse: Boolean, have: List<Message>): Array<Message?> {
        val hit = arrayOfNulls<Message>(l.size); val used = HashSet<Long>(); val at = LongArray(have.size) { have[it].at }
        fun pass(before: Long, after: Long, ok: (PackLine, Message) -> Boolean) = l.forEachIndexed { i, x ->
            if (hit[i] != null) return@forEachIndexed
            var k = at.binarySearch(x.at - before).let { if (it < 0) -it - 1 else it }; while (k > 0 && at[k - 1] >= x.at - before) k--
            var best: Message? = null
            while (k < have.size && at[k] <= x.at + after) { val m = have[k++]; if (m.id !in used && m.out == (x.sender == me) && ok(x, m) && (best == null || !coarse && kotlin.math.abs(m.at - x.at) < kotlin.math.abs(best.at - x.at))) best = m }
            if (best != null) { hit[i] = best; used += best.id }
        }
        fun bee(m: Message) = m.uniq.startsWith(Beeper.PREFIX)
        fun text(x: PackLine, m: Message) = x.kind.isEmpty() && m.text.trim() == x.text
        fun pic(x: PackLine, m: Message) = x.kind.isNotEmpty() && Media.kindOf(m.text) == Media.TAGS[x.kind]
        if (coarse) { pass(0, 59_999) { x, m -> text(x, m) || pic(x, m) }; pass(60_000, 119_999) { x, m -> !bee(m) && (text(x, m) || pic(x, m)) } }
        else {
            pass(1_500, 1_500) { x, m -> text(x, m) || pic(x, m) }
            // Beeper 和下載檔用同一個時間：時間一樣、只是寫法不同（例如分享連結），也是同一則
            pass(5, 5) { x, m -> bee(m) && x.kind.isEmpty() == (Media.kindOf(m.text) == null) }
            pass(120_000, 120_000) { x, m -> text(x, m) }
            pass(30_000, 30_000) { x, m -> !bee(m) && pic(x, m) }
        }
        return hit
    }

    // ── Beeper ──

    /**
     * Beeper 的聊天室對到這裡的哪一間；沒有就開一間。
     * 靠名字對，所以只有兩邊都剛好一間同名時才合併，免得兩個同名的人混在一起。
     * @param before 之前對過的 @param taken 已經接上別的 Beeper 聊天室
     */
    suspend fun linkBeeper(c: BeeChat, before: String?, unique: Boolean, taken: (String) -> Boolean): String = lock.withLock {
        val people = dao.people(); before?.let { dao.room(it) }?.let { return@withLock it.id }
        val same = dao.rooms().filter { it.platform == c.platform.id && it.isGroup == c.group && it.name == c.title && !isActivity(it) }
        if (before == null && unique) same.singleOrNull()?.takeIf { !taken(it.id) }?.let { return@withLock it.id }
        // 用「只有名字」的代號開，之後通知來了才接得上；名字重複就用 Beeper 的代號
        val plain = roomId(c.platform, c.title); val id = before ?: if (unique && same.isEmpty() && !taken(plain) && dao.room(plain) == null) plain else roomId(c.platform, Beeper.PREFIX + c.id)
        dao.upsertRoom(link(ChatRoom(id, c.platform.id, c.title, c.group, firstAt = c.at, lastAt = c.at), people)); id
    }

    /** @return 新增幾則。通知記過的同一則不會重複，會換成 Beeper 比較準的時間。 */
    suspend fun mergeBeeper(room: String, c: BeeChat, rows: List<BeeMessage>): Int = lock.withLock {
        var r = dao.room(room) ?: return@withLock 0
        if (rows.isEmpty()) return@withLock 0
        val near = 120_000L; val have = dao.between(room, rows.minOf { it.at } - near, rows.maxOf { it.at } + near)
        val known = have.mapTo(HashSet()) { it.uniq }; val pool = have.filter { !it.uniq.startsWith(Beeper.PREFIX) && !it.uniq.startsWith(ATTACHED) && it.kind == Message.KIND_CHAT }.toMutableList()
        val fresh = ArrayList<Message>()
        for (m in rows.sortedBy { it.at }) {
            val uniq = Beeper.PREFIX + m.id; if (!known.add(uniq)) continue
            val hit = pool.filter { it.out == m.out && kotlin.math.abs(it.at - m.at) <= near && (it.text.trim() == m.text || sameMedia(it.text, m.text)) }
                .minWithOrNull(compareBy({ it.sender != m.sender }, { kotlin.math.abs(it.at - m.at) }))
            if (hit != null) { pool.remove(hit); dao.claim(hit.id, uniq, m.at, if (r.isGroup) m.sender else hit.sender) }
            else fresh += Message(roomId = room, sender = m.sender, text = m.text, at = m.at, out = m.out, uniq = uniq)
        }
        val ids = dao.insertAll(fresh); val added = ids.count { it > 0 }; val incoming = fresh.filterIndexed { i, m -> ids[i] > 0 && !m.out }.size
        r = r.copy(firstAt = minOf(r.firstAt, rows.minOf { it.at }), unread = if (isOpen(r) || c.unread == 0) 0 else minOf(c.unread, r.unread + incoming))
        dao.upsertRoom(r); refreshLast(room)
        if (incoming > 0 && !isOpen(r)) fresh.last { !it.out }.let { if (it.at > System.currentTimeMillis() - 300_000) app.alerts.message(r, it.sender, it.text) }
        added
    }

    /** 在 Beeper 或別的裝置看過了 */
    suspend fun seenElsewhere(room: String) = lock.withLock { dao.room(room)?.let { if (it.unread > 0) dao.upsertRoom(it.copy(unread = 0)) } }

    suspend fun deleteMessage(id: Long, room: String) = lock.withLock { 
        val m = dao.message(id); m?.let { app.beeper.deletedMessage(it.uniq) }; dao.deleteMessage(id); m?.let { drop(it.file) }; refreshLast(room)
    }

    /** 沒有別則訊息用到，就把檔案刪掉 */
    private suspend fun drop(file: String) { if (file.isNotEmpty() && dao.uses(file) == 0) app.media.delete(file) }

    // ── 照片和檔案 ──

    /** 使用者自己放進來的。 @return 放了幾個 */
    suspend fun attach(room: String, files: List<Stored>, out: Boolean): Int = lock.withLock {
        val r = dao.room(room) ?: return@withLock 0
        // 剛放進來的一批，時間會排到幾十毫秒後；接著放的要排在它們後面
        val now = System.currentTimeMillis().let { if (r.lastAt in it..it + 60_000) r.lastAt + 1 else it }
        val n = files.filterIndexed { i, f -> dao.insert(Message(roomId = room, sender = if (out || r.isGroup) "" else r.name, text = Media.text(f), at = now + i, out = out, uniq = ATTACHED + hash("$room|$now|$i"), file = f.file, fileName = f.label)) > 0 }.size
        refreshLast(room); n
    }

    /** 那一則只有「[照片]」，補上圖 */
    suspend fun fill(id: Long, f: Stored) = lock.withLock { val old = dao.message(id) ?: return@withLock; dao.setFile(id, f.file, f.label); if (old.file != f.file) drop(old.file) }

    suspend fun clearMedia() = lock.withLock { dao.clearFiles(); app.media.clear() }

    /**
     * Beeper 的通知帶來的照片：靠「誰、什麼時候」找到那一則。找到兩間以上就不放，免得放錯人。
     * @return 要不要再等（那一則可能還沒讀進來）
     */
    suspend fun beeperPicture(sender: String, conversation: String, at: Long, f: Stored): Boolean = lock.withLock {
        val rooms = dao.rooms().associateBy { it.id }
        val fits = dao.fromBeeper(at - 15_000, at + 15_000).filter { m ->
            val r = rooms[m.roomId] ?: return@filter false
            Media.kindOf(m.text) != null && if (r.isGroup) m.sender == sender && (conversation.isEmpty() || conversation == r.name) else m.sender == sender || r.name == sender
        }
        if (fits.isEmpty()) return@withLock true
        if (fits.distinctBy { it.roomId }.size > 1) return@withLock false
        val m = fits.minBy { kotlin.math.abs(it.at - at) }
        // 同一張有時先給小的、再給大的
        if (m.file.isEmpty() || m.file != f.file && kotlin.math.abs(m.at - at) <= 1_500 && app.media.file(m.file).length() < f.size) { dao.setFile(m.id, f.file, f.label); drop(m.file) }
        false
    }

    private fun sameMedia(a: String, b: String) = Media.kindOf(a).let { it != null && it == Media.kindOf(b) }


    suspend fun deleteRoom(room: String) = lock.withLock {
        val files = dao.filesOf(room); app.beeper.deletedRoom(room); dao.deleteMessagesOf(room); dao.deleteRoom(room); ReplyHub.forget(room); Avatars.delete(app, room); files.forEach { drop(it) }
    }

    /** 超過保留期限的訊息 */
    suspend fun prune(now: Long = System.currentTimeMillis()): Int = lock.withLock {
        val d = app.settings.current.keepDays; if (d <= 0) return@withLock 0
        val before = dao.files(); val n = dao.deleteBefore(now - d * 86_400_000L)
        if (n > 0) { dao.rooms().forEach { refreshLast(it.id) }; dao.files().toSet().let { used -> before.forEach { if (it !in used) app.media.delete(it) } } }
        n
    }

    /** 選了又沒放進聊天室的檔案，順手清掉 */
    suspend fun sweep() = lock.withLock { app.media.sweep(dao.files().toSet()) }

    private suspend fun refreshLast(room: String) {
        val r = dao.room(room) ?: return; val m = dao.recent(room, 1).firstOrNull()
        dao.upsertRoom(r.copy(lastText = when { m == null -> ""; r.isGroup && m.sender.isNotEmpty() -> "${m.sender}：${m.text}"; else -> m.text }, lastOut = m?.out ?: false, lastAt = m?.at ?: r.lastAt))
    }

    private fun trace(t: Trace) = _traces.update { (listOf(t) + it).take(60) }

    companion object {
        /** 使用者自己放進來的照片和檔案 */
        private const val ATTACHED = "att|"
        /** 這間「聊天室」其實只是貼文互動 */
        fun isActivity(r: ChatRoom): Boolean = Platform.of(r.platform)?.let { r.id == roomId(it, "act:" + NotificationParser.fold(r.name)) } == true
        fun roomId(p: Platform, raw: String) = hash(p.id + "|" + raw)
        fun hash(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }
}
