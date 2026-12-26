package com.kamaje122.kmpeople.core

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

sealed interface SyncState {
    data object Idle : SyncState
    data class Running(val count: Int) : SyncState
    data class Done(val people: Int) : SyncState
    data class Failed(val message: String, val badToken: Boolean = false) : SyncState
}

/** Notion → 手機。只讀，不會改 Notion 裡的任何東西。 */
class PeopleSync(private val app: KmApp) {
    val state = MutableStateFlow<SyncState>(SyncState.Idle)
    /** 測試時指到假的伺服器 */
    var base = BuildConfig.NOTION_BASE
    private val lock = Mutex()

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
            val rows = api(token).rows(s.notionDb) { state.value = SyncState.Running(it) }
            val fresh = NotionParser.people(rows, SecretBox::seal)
            // 資料庫忽然變成空的，多半是權限被關掉，不要因此把整本通訊錄清掉
            if (fresh.isEmpty()) throw NotionException("這個資料庫裡沒有任何人")
            save(fresh)
            app.settings.update { it.copy(lastSync = System.currentTimeMillis()) }
            app.recorder.rematch()
            SyncState.Done(fresh.count { !it.child })
        } catch (e: CancellationException) { state.value = SyncState.Idle; throw e }
        catch (e: NotionException) { SyncState.Failed(e.message!!, e.badToken) }
        catch (e: Exception) { SyncState.Failed("讀取 Notion 時發生問題（${e.javaClass.simpleName}）") }
        state.value = result
        result
    }

    private suspend fun save(fresh: List<Person>) {
        val old = app.db.dao().people().associateBy { it.id }
        val now = fresh.map { p -> old[p.id]?.let { p.copy(pinned = it.pinned, notes = it.notes, notesFor = it.notesFor) } ?: p }
        val ids = now.mapTo(HashSet()) { it.id }
        // Notion 裡刪掉的人：從通訊錄消失，但對話還在
        val gone = old.values.filter { it.id !in ids && !it.gone }.map { it.copy(gone = true) }
        app.db.dao().upsertPeople(now + gone)
    }

    /** 個人資料頁打開時才讀內文；Notion 沒改過就用上次的。 */
    suspend fun notes(p: Person): Person {
        if (p.notesFor == p.editedAt && p.editedAt.isNotEmpty()) return p
        val body = try { api().body(p.id) } catch (e: NotionException) { return p }
        val now = (app.db.dao().person(p.id) ?: return p).copy(notes = body, notesFor = p.editedAt)
        app.db.dao().upsertPeople(listOf(now))
        return now
    }

    suspend fun disconnect() {
        SecretBox.setToken(app, "")
        app.settings.update { it.copy(notionDb = "", notionDbName = "", lastSync = 0) }
        state.value = SyncState.Idle
    }
}
