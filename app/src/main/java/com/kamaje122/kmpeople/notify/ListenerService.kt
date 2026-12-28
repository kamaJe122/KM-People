package com.kamaje122.kmpeople.notify

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.kamaje122.kmpeople.core.Beeper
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
        // 還留在通知欄的先補記（舊的先）
        runCatching { activeNotifications?.sortedBy { it.postTime }?.forEach(km.recorder::accept) }
        _connected.value = true; live = this; km.quiet.check()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected(); _connected.value = false; live = null
        requestRebind(ComponentName(this, ListenerService::class.java))
    }

    override fun onDestroy() { _connected.value = false; live = null; super.onDestroy() }
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        km.recorder.accept(sbn); km.alerts.ringing(sbn)
        // Beeper 自己不一定會說有新訊息，用通知來提醒去看一下；它的通知只拿照片
        if (sbn.packageName == Beeper.PKG) km.beeper.pictures(sbn)
        if (sbn.packageName == Beeper.PKG || Platform.ofPackage(sbn.packageName) != null) km.beeper.poke()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap?, reason: Int) {
        if (reason == REASON_CLICK || reason == REASON_APP_CANCEL || reason == REASON_APP_CANCEL_ALL) km.recorder.seen(sbn)
    }

    companion object {
        /** 連著的時候才能開關勿擾 */
        @Volatile var live: Quiet.Phone? = null
            private set
        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected
    }
}
