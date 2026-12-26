package com.kamaje122.kmpeople.notify

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.kamaje122.kmpeople.km
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 聽五個平台的通知。其他 App 的通知直接略過，連看都不看。 */
class ListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        // 還留在通知欄的先補記（舊的先）
        runCatching { activeNotifications?.sortedBy { it.postTime }?.forEach(km.recorder::accept) }
        _connected.value = true
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected(); _connected.value = false
        requestRebind(ComponentName(this, ListenerService::class.java))
    }

    override fun onDestroy() { _connected.value = false; super.onDestroy() }
    override fun onNotificationPosted(sbn: StatusBarNotification) = km.recorder.accept(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap?, reason: Int) {
        if (reason == REASON_CLICK || reason == REASON_APP_CANCEL || reason == REASON_APP_CANCEL_ALL) km.recorder.seen(sbn)
    }

    companion object {
        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected
    }
}
