package com.kamaje122.kmpeople.notify

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.kamaje122.kmpeople.core.Beeper
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.core.Recorder
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.km
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 聽七個平台的通知。另外只看電話 App 的「來電」（[Alerts.ringing]），其他 App 的通知直接略過。 */
class ListenerService : NotificationListenerService(), Quiet.Phone {
    override var filter: Int
        get() = currentInterruptionFilter
        set(v) = requestInterruptionFilter(v)

    override fun onListenerConnected() {
        super.onListenerConnected()
        _connected.value = true; live = this; service = this; km.quiet.check()
        // 先同步把通知欄裡還在的「打開／回覆」入口補回記憶體，不等資料庫排隊，更新完就能直接開
        restoreIntents()
        // 還留在通知欄的訊息再進佇列補記（舊的先）
        runCatching { activeNotifications?.sortedBy { it.postTime }?.forEach(km.recorder::accept) }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected(); _connected.value = false; live = null; service = null
        requestRebind(ComponentName(this, ListenerService::class.java))
    }

    override fun onDestroy() { _connected.value = false; live = null; service = null; super.onDestroy() }
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        km.recorder.accept(sbn); km.alerts.ringing(sbn)
        // Beeper 自己不一定會說有新訊息，用通知來提醒去看一下；它的通知只拿照片
        if (sbn.packageName == Beeper.PKG) km.beeper.pictures(sbn)
        if (sbn.packageName == Beeper.PKG || Platform.ofPackage(sbn.packageName) != null) km.beeper.poke()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap?, reason: Int) {
        if (reason == REASON_CLICK || reason == REASON_APP_CANCEL || reason == REASON_APP_CANCEL_ALL) km.recorder.seen(sbn)
    }

    /** 立刻掃一次目前還在通知欄的聊天通知，把「直接打開」入口補回記憶體。 */
    fun restoreIntents() {
        runCatching {
            activeNotifications?.sortedBy { it.postTime }?.forEach { sbn ->
                val p = Platform.ofPackage(sbn.packageName) ?: return@forEach
                val parsed = NotificationParser.parse(sbn.packageName, sbn.notification, sbn.postTime) as? Parsed.Chat ?: return@forEach
                val id = Recorder.roomId(p, parsed.rawKey)
                ReplyHub.remember(id, sbn.notification, parsed.activity, p, parsed.name)
                if (parsed.rawKey != parsed.name) {
                    ReplyHub.remember(Recorder.roomId(p, parsed.name), sbn.notification, parsed.activity, p, parsed.name)
                }
            }
        }
    }

    companion object {
        /** 連著的時候才能開關勿擾 */
        @Volatile var live: Quiet.Phone? = null
            private set
        @Volatile private var service: ListenerService? = null
        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected

        /** 更新 App 或剛啟動時，通知系統立刻重新掛載監聽服務；已連著就當場補掃一次通知欄入口。 */
        fun ensureBound(c: Context) {
            service?.let { it.restoreIntents(); return }
            if (Phone.hasAccess(c)) runCatching { requestRebind(ComponentName(c, ListenerService::class.java)) }
        }

        fun syncActiveIntents() {
            service?.restoreIntents()
        }
    }
}
