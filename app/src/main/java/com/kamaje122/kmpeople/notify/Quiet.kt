package com.kamaje122.kmpeople.notify

import android.app.AlarmManager
import android.content.Context
import android.service.notification.NotificationListenerService
import com.kamaje122.kmpeople.KmApp
import java.time.LocalDateTime

/**
 * 依班別安靜：睡覺時段開手機的「勿擾」，時間到自動關。
 * 用的是「通知存取權」本來就有的能力，不用再多一個權限。只在進出時段時動一次，中間使用者自己關掉就尊重他。
 */
class Quiet(private val app: KmApp) {
    private val prefs = app.getSharedPreferences("km_quiet", Context.MODE_PRIVATE)
    private val shift get() = app.settings.current.let { s -> s.shifts.firstOrNull { it.name == s.shift } }

    fun inside(now: LocalDateTime = LocalDateTime.now()) = shift?.has(now.hour * 60 + now.minute) == true

    /** 現在該開還是該關，順便排好下一次 */
    @Synchronized
    fun check(now: LocalDateTime = LocalDateTime.now(), phone: Phone? = ListenerService.live) {
        val s = shift; val on = inside(now)
        if (phone != null && on != prefs.getBoolean("in", false)) {
            // 本來就開著勿擾的話是別人開的，時間到也不要幫他關
            if (on) { val mine = phone.filter == NotificationListenerService.INTERRUPTION_FILTER_ALL; if (mine) phone.filter = NotificationListenerService.INTERRUPTION_FILTER_PRIORITY; prefs.edit().putBoolean("mine", mine).putBoolean("in", true).apply() }
            else { if (prefs.getBoolean("mine", false) && phone.filter == NotificationListenerService.INTERRUPTION_FILTER_PRIORITY) phone.filter = NotificationListenerService.INTERRUPTION_FILTER_ALL; prefs.edit().clear().apply() }
        }
        if (s == null || s.from == s.to) { app.getSystemService(AlarmManager::class.java).cancel(Alerts.intent(app, Alerts.QUIET)); return }
        val today = now.toLocalDate().atStartOfDay()
        Alerts.alarm(app, Alerts.QUIET, listOf(s.from, s.to).flatMap { m -> listOf(today.plusMinutes(m.toLong()), today.plusDays(1).plusMinutes(m.toLong())) }.filter { it.isAfter(now) }.min())
    }

    /** 手機的勿擾開關 */
    interface Phone { var filter: Int }
}
