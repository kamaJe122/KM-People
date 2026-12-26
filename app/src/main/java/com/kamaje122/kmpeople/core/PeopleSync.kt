package com.kamaje122.kmpeople.core

import android.os.SystemClock
import com.kamaje122.kmpeople.BuildConfig
import com.kamaje122.kmpeople.KmApp
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.notion.NotionApi
import com.kamaje122.kmpeople.notion.NotionException
import com.kamaje122.kmpeople.notion.NotionParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

sealed interface SyncState {
    data object Idle : SyncState
    data class Running(val count: Int) : SyncState
    data class Done(val people: Int) : SyncState
    data class Failed(val message: String, val badToken: Boolean = false) : SyncState
}

/** Notion → 手機。這裡只讀；要改 Notion 的動作都在 [PeopleEditor]。 */
class PeopleSync(private val app: KmApp) {
    val state = MutableStateFlow<SyncState>(SyncState.Idle)
    /** 測試時指到假的伺服器 */
    var base = BuildConfig.NOTION_BASE
    private val lock = Mutex()
    /** 改手機裡的通訊錄時排隊，免得讀取和存檔互相蓋掉 */
    private val saving = Mutex()
    /** 剛從 App 存進 Notion 的人和時間 */
    private val written = ConcurrentHashMap<String, Long>()

    fun api(token: String = SecretBox.token(app)) = NotionApi(token, base)
    val connected: Boolean get() = app.settings.current.notionDb.isNotEmpty()

    /** 打開 App 時呼叫：超過設定的時間才會真的去讀。 */
    suspend fun ifDue() {
        val s = app.settings.current
        if (connected && s.syncHours > 0 && System.currentTimeMillis() - s.lastSync > s.syncHours * 3_600_000L) run()
    }

    suspend fun run(): SyncState = lock.withLock {
        val s = app.settings.current
        if (s.notionDb.isEmpty()) return@withLock SyncState.Idle
        state.value = SyncState.Running(0)
        val result = try {
            val token = SecretBox.token(app)
            if (token.isEmpty()) throw NotionException("Notion 金鑰不見了，請重新貼上一次", true)
            val start = SystemClock.elapsedRealtime()
            val rows = api(token).rows(s.notionDb) { state.value = SyncState.Running(it) }
            val fresh = NotionParser.people(rows, SecretBox::seal)
            // 資料庫忽然變成空的，多半是權限被關掉，不要因此把整本通訊錄清掉
            if (fresh.isEmpty()) throw NotionException("這個資料庫裡沒有任何人")
            save(fresh, start)
            app.settings.update { it.copy(lastSync = System.currentTimeMillis()) }
            app.recorder.rematch()
            SyncState.Done(fresh.count { !it.child })
        } catch (e: CancellationException) { state.value = SyncState.Idle; throw e }
        catch (e: NotionException) { SyncState.Failed(e.message!!, e.badToken) }
        catch (e: Exception) { SyncState.Failed("讀取 Notion 時發生問題（${e.javaClass.simpleName}）") }
        state.value = result
        result
    }

    private suspend fun save(fresh: List<Person>, start: Long) = saving.withLock {
        val old = app.db.dao().people().associateBy { it.id }
        // 讀到一半（或剛讀之前）才從 App 存的人：手機裡的比較新，這次先不動他
        val mine = written.filterValues { it > start - 60_000 }.keys.filterTo(HashSet()) { it in old }
        val now = fresh.filter { it.id !in mine }.map { keep(it, old[it.id]) }
        val ids = fresh.mapTo(HashSet()) { it.id }
        // Notion 裡刪掉的人：從通訊錄消失，但對話還在
        val gone = old.values.filter { it.id !in ids && it.id !in mine && !it.gone }.map { it.copy(gone = true) }
        app.db.dao().upsertPeople(now + gone)
    }

    /** 換上新資料，但留著手機自己記的東西。 */
    private fun keep(p: Person, old: Person?) = if (old == null) p else p.copy(pinned = old.pinned, notes = old.notes, notesFor = old.notesFor)

    /** 剛從 App 存進 Notion 的一個人，馬上放進通訊錄，不用等下次讀取。 */
    suspend fun put(p: Person) = saving.withLock {
        written[p.id] = SystemClock.elapsedRealtime()
        val old = app.db.dao().person(p.id)
        app.db.dao().upsertPeople(listOf(keep(p, old).copy(icon = old?.icon.orEmpty())))
    }

    /** 個人資料頁打開時才讀內文；Notion 沒改過就用上次的。 */
    suspend fun notes(p: Person): Person {
        if (p.notesFor == p.editedAt && p.editedAt.isNotEmpty()) return p
        val body = try { api().body(p.id) } catch (e: NotionException) { return p }
        return saving.withLock {
            val now = (app.db.dao().person(p.id) ?: return p).copy(notes = body, notesFor = p.editedAt)
            app.db.dao().upsertPeople(listOf(now)); now
        }
    }

    suspend fun disconnect() {
        SecretBox.setToken(app, "")
        app.settings.update { it.copy(notionDb = "", notionDbName = "", lastSync = 0) }
        state.value = SyncState.Idle
    }
}
