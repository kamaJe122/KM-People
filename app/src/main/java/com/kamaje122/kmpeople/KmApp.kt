package com.kamaje122.kmpeople

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.os.Build
import com.kamaje122.kmpeople.core.Avatars
import com.kamaje122.kmpeople.core.Beeper
import com.kamaje122.kmpeople.core.Cloud
import com.kamaje122.kmpeople.core.Importer
import com.kamaje122.kmpeople.core.Packs
import com.kamaje122.kmpeople.core.Media
import com.kamaje122.kmpeople.core.PeopleEditor
import com.kamaje122.kmpeople.core.PeopleSync
import com.kamaje122.kmpeople.core.RealmShortcuts
import com.kamaje122.kmpeople.core.Recorder
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.data.AppDatabase
import com.kamaje122.kmpeople.data.AppSettings
import com.kamaje122.kmpeople.data.Backup
import com.kamaje122.kmpeople.data.Mark
import com.kamaje122.kmpeople.data.MarkStore
import com.kamaje122.kmpeople.data.Realm
import com.kamaje122.kmpeople.data.RealmStore
import com.kamaje122.kmpeople.data.SettingsStore
import com.kamaje122.kmpeople.maps.GoogleMaps
import com.kamaje122.kmpeople.notify.Alerts
import com.kamaje122.kmpeople.notify.Quiet
import com.kamaje122.kmpeople.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONObject

class KmApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val db by lazy { AppDatabase.open(this) }
    val settings by lazy { SettingsStore(this) }
    val marks by lazy { MarkStore(this) }
    val realms by lazy { RealmStore(this) { list, removed -> RealmShortcuts.sync(this, list, removed) } }
    val alerts by lazy { Alerts(this) }
    val quiet by lazy { Quiet(this) }
    val recorder by lazy { Recorder(this) }
    val sync by lazy { PeopleSync(this) }
    val editor by lazy { PeopleEditor(this) }
    val media by lazy { Media(this) }
    val importer by lazy { Importer(this) }
    val packs by lazy { Packs(this) }
    val beeper by lazy { Beeper(this) }
    val cloud by lazy { Cloud(this) }
    val updater by lazy { UpdateManager(this) }

    // 開機後系統會為了讀通知而叫醒 App，所以在這裡排就夠了，不用要開機權限
    override fun onCreate() { super.onCreate(); com.kamaje122.kmpeople.notify.ListenerService.ensureBound(this); RealmShortcuts.sync(this, realms.current); if (settings.current.cloud) cloud.schedule(); if (settings.current.beeper) { beeper.watch(); beeper.poke() }; alerts.start(); alerts.catchUp(); quiet.check() }

    /** 讓啟動畫面的底色跟 App 主題一致，夜間打開不會先閃一片白（Android 12 以上）。 */
    fun applyNightMode() {
        if (Build.VERSION.SDK_INT < 31) return
        val mode = when (settings.current.theme) { 1 -> UiModeManager.MODE_NIGHT_NO; 2 -> UiModeManager.MODE_NIGHT_YES; else -> UiModeManager.MODE_NIGHT_AUTO }
        runCatching { getSystemService(UiModeManager::class.java).setApplicationNightMode(mode) }
    }

    /** 備份裡除了對話以外、自己加的東西 */
    fun own(): JSONObject = settings.current.own().put("marks", Mark.json(marks.state.value)).put("realms", Realm.listToJson(realms.current))

    /** 併入備份：已經有的不重複。 @return 新增幾則訊息 */
    suspend fun restore(b: Backup.Content): Int {
        val dao = db.dao(); val have = dao.rooms().associateBy { it.id }
        b.rooms.forEach { r -> val old = have[r.id]; dao.upsertRoom(if (old == null || r.lastAt > old.lastAt) r.copy(personId = r.personId ?: old?.personId, unread = old?.unread ?: 0) else old.copy(personId = old.personId ?: r.personId)) }
        val old = marks.state.value; marks.change { now -> now + Mark.all(b.own.optJSONObject("marks") ?: JSONObject()).mapValues { (k, m) -> old[k]?.with(m) ?: m } }
        realms.change { now -> Realm.merge(now, Realm.listFromJson(b.own.optJSONArray("realms"))) }
        settings.update { s ->
            s.copy(replies = AppSettings.replies(b.own)?.let { if (s.replies == AppSettings.REPLIES) it else (s.replies + it).distinct() } ?: s.replies,
                folders = (s.folders + AppSettings.folders(b.own).orEmpty()).distinct(), searches = (s.searches + AppSettings.searches(b.own).orEmpty()).distinct())
        }
        return b.messages.count { dao.insert(it) > 0 }
    }

    /** 清空手機裡的一切；Notion 和雲端上的備份不受影響。 */
    suspend fun wipe() {
        beeper.wipe(); sync.disconnect(); db.dao().clearAll(); Avatars.clear(this); media.clear(); ReplyHub.clear(); importer.wipe(); packs.wipe(); GoogleMaps(this).clear()
        marks.change { emptyMap() }; realms.change { emptyList() }; alerts.wipe()
        settings.update { AppSettings().let { d -> it.copy(replies = d.replies, folders = d.folders, searches = d.searches, groupBy = "", dueFields = emptySet(), shift = "", shifts = d.shifts) } }; quiet.check()
        // 放最後：可能要等正在上傳的那一份傳完
        cloud.turnOff()
    }
}

val Context.km: KmApp get() = applicationContext as KmApp
