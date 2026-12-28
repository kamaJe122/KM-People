package com.kamaje122.kmpeople.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kamaje122.kmpeople.KmApp
import com.kamaje122.kmpeople.core.Matcher
import com.kamaje122.kmpeople.core.Recorder
import com.kamaje122.kmpeople.data.AppSettings
import com.kamaje122.kmpeople.data.ChatRoom
import com.kamaje122.kmpeople.data.MessageRow
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.update.UpdateInfo
import com.kamaje122.kmpeople.update.UpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

/** 列表上的一間聊天室：一個人（把他在各平台的聊天合在一起），或是還不知道是誰的／群組。 */
data class ChatThread(val key: String, val person: Person?, val rooms: List<ChatRoom>) {
    private val last = rooms.maxByOrNull { it.lastAt }
    val name: String get() = person?.name ?: last?.name ?: "？"
    val isGroup: Boolean get() = person == null && last?.isGroup == true
    val unknown: Boolean get() = person == null && !isGroup
    val lastAt: Long get() = last?.lastAt ?: 0
    val lastText: String get() = last?.lastText.orEmpty()
    val lastOut: Boolean get() = last?.lastOut == true
    val lastPlatform: Platform? get() = last?.let { Platform.of(it.platform) }
    val platforms: List<Platform> get() = rooms.sortedByDescending { it.lastAt }.mapNotNull { Platform.of(it.platform) }.distinct()
    val unread: Int get() = rooms.sumOf { it.unread }
    val pinned: Boolean get() = person?.pinned ?: (last?.pinned == true)
    /** 可以傳訊息的聊天室，一個帳號一間，最近的在前面。那個平台只有貼文互動時才列貼文，排最後。 */
    val chats: List<ChatRoom> get() = rooms.sortedByDescending { it.lastAt }.let { l -> val (post, chat) = l.partition(Recorder::isActivity); chat + post.filter { p -> chat.none { it.platform == p.platform } } }
    /** 這個平台有兩個以上的帳號 */
    fun several(platform: String): Boolean = rooms.count { it.platform == platform && !Recorder.isActivity(it) } > 1
    /** 「IG」；同平台有好幾個帳號時是「IG・ming.work」，連名字都一樣就加編號 */
    fun label(r: ChatRoom): String {
        val x = Platform.of(r.platform)?.label.orEmpty(); if (!several(r.platform) || Recorder.isActivity(r)) return x
        val twins = rooms.filter { it.platform == r.platform && it.name == r.name && !Recorder.isActivity(it) }.sortedWith(compareBy({ it.firstAt }, { it.id }))
        return "$x・${r.name}" + if (twins.size > 1) "（${twins.indexOfFirst { it.id == r.id } + 1}）" else ""
    }
    /** 每個可以打開的地方：聊天室，加上填了帳號、還沒收過訊息的 */
    fun doors(p: Platform): List<Door> {
        val mine = chats.filter { it.platform == p.id }; val all = person?.accounts(p).orEmpty(); val taken = mine.associateWith { Matcher.accountOf(person, it, mine.size == 1) }
        val rest = all.filter { it !in taken.values }.map { Door(p, null, it) }
        // 有一間對不到帳號、也剛好剩一個帳號：多半是同一個，合成一行
        val lost = mine.singleOrNull { taken[it] == null }
        return if (lost != null && rest.size == 1) mine.map { Door(p, it, taken[it] ?: rest[0].account) } else mine.map { Door(p, it, taken[it].orEmpty()) } + rest
    }
    fun label(d: Door): String = if (d.room != null) label(d.room) else d.platform.label + "・" + if (d.platform == Platform.SMS || d.platform == Platform.WHATSAPP) d.account else Matcher.account(d.account)
    /** 自動配對、還沒確認過的 */
    val toConfirm: List<ChatRoom> get() = rooms.filter { it.autoLinked }
}

data class Door(val platform: Platform, val room: ChatRoom?, val account: String)

data class HomeState(val people: List<Person> = emptyList(), val threads: List<ChatThread> = emptyList(), val loaded: Boolean = false) {
    val byId: Map<String, Person> by lazy { people.associateBy { it.id } }
    /** 通訊錄裡看得到的人，照姓氏筆畫排好 */
    val contacts: List<Person> by lazy { val c = Collator.getInstance(Locale.TAIWAN); people.filter { !it.child && !it.gone }.sortedWith { a, b -> c.compare(a.name, b.name) } }
    fun thread(key: String): ChatThread? = threads.firstOrNull { it.key == key } ?: byId[key]?.let { ChatThread(key, it, emptyList()) }
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val km = app as KmApp
    private val dao = km.db.dao()

    val home = combine(dao.peopleFlow(), dao.roomsFlow()) { people, rooms ->
        val byId = people.associateBy { it.id }
        val (known, other) = rooms.partition { it.personId != null && it.personId in byId }
        val list = known.groupBy { it.personId!! }.map { (id, r) -> ChatThread(id, byId[id], r) } + other.map { ChatThread(it.id, null, listOf(it)) }
        HomeState(people, list.sortedWith(compareByDescending<ChatThread> { it.pinned }.thenByDescending { it.lastAt }), true)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    val messageCount = dao.countFlow().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val syncState = km.sync.state
    val updateState = km.updater.state
    val tab = MutableStateFlow(0)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            km.sync.ifDue(); km.recorder.prune(); km.recorder.sweep(); km.importer.clean()
            launch { km.cloud.run() }
            val s = km.settings.current
            if (s.autoUpdate && System.currentTimeMillis() - s.lastUpdateCheck > 86_400_000L) {
                if (km.updater.check() !is UpdateState.Error) set { it.copy(lastUpdateCheck = System.currentTimeMillis()) } else km.updater.reset()
            }
        }
    }

    fun set(f: (AppSettings) -> AppSettings) = km.settings.update(f)
    fun messages(t: ChatThread, n: Int): Flow<List<MessageRow>> = if (t.person != null) dao.ofPerson(t.key, n) else dao.ofRoom(t.key, n)
    suspend fun search(q: String): List<MessageRow> = dao.search(q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"))

    /** 匯出成純文字，舊的在上面。 */
    suspend fun transcript(t: ChatThread): String {
        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"); val zone = java.time.ZoneId.systemDefault()
        return "和 ${t.name} 的對話\n\n" + messages(t, 20_000).first().asReversed().joinToString("\n") { m ->
            "${java.time.Instant.ofEpochMilli(m.at).atZone(zone).format(fmt)}　${Platform.of(m.platform)?.label}　${if (m.out) "我" else m.sender}：${m.text}"
        }
    }

    fun suggestions(r: ChatRoom, people: List<Person>): List<Person> {
        val by = people.associateBy { it.id }; val m = Matcher.match(Platform.of(r.platform) ?: return emptyList(), r.name, r.name, people)
        return (listOfNotNull(m.auto) + m.suggestions).distinct().mapNotNull { by[it] }
    }

    fun read(t: ChatThread) = io { if (t.unread > 0) km.recorder.read(t.rooms.map { it.id }) }
    fun assign(room: String, person: String) = io { km.recorder.assign(room, person) }
    fun confirm(room: String) = io { km.recorder.confirm(room) }
    fun detach(room: String) = io { km.recorder.detach(room) }
    fun deleteMessage(m: MessageRow) = io { km.recorder.deleteMessage(m.id, m.roomId) }
    fun deleteChat(t: ChatThread) = io { t.rooms.forEach { km.recorder.deleteRoom(it.id) } }
    fun pin(t: ChatThread) = io {
        val on = !t.pinned
        if (t.person != null) dao.person(t.key)?.let { dao.upsertPeople(listOf(it.copy(pinned = on))) } else km.recorder.edit(t.key) { it.copy(pinned = on) }
    }

    // ── 編輯 ──
    private val sessions = HashMap<String, EditSession>()
    fun edit(id: String, room: String): EditSession = sessions.getOrPut("$id|$room") { EditSession(this, id, room) }
    fun endEdit(s: EditSession) { sessions.values.remove(s) }

    // ── 匯入 LINE ──
    /** 別的 App 分享檔案進來，畫面要跳到匯入頁 */
    val shared = MutableStateFlow(false)
    /** 分享進來的是照片或檔案，畫面要跳到「放進誰的聊天室」 */
    val files = MutableStateFlow(false)
    fun receive(uris: List<android.net.Uri>) = io { km.media.receive(uris) }
    var lastShared: android.net.Uri? = null
    fun importFile(uri: android.net.Uri) { lastShared = uri; io { km.importer.read(uri) } }
    /** 平台的下載檔，畫面要跳到搬照片那一頁 */
    val packed = MutableStateFlow(false)
    fun openPacks(uris: List<android.net.Uri>) = io { km.packs.read(uris) }
    fun importSave(me: String) = io { km.importer.save(me) }

    fun syncNow() = io { km.sync.run() }
    fun checkUpdate() = io { km.updater.check(); set { it.copy(lastUpdateCheck = System.currentTimeMillis()) } }
    fun downloadUpdate(i: UpdateInfo) { km.updater.markDownloading(i); io { km.updater.download(i) } }
    fun io(f: suspend () -> Unit) { km.scope.launch { f() } }
}
