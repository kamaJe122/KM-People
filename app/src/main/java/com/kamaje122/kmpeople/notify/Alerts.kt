package com.kamaje122.kmpeople.notify

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import com.kamaje122.kmpeople.KmApp
import com.kamaje122.kmpeople.R
import com.kamaje122.kmpeople.core.Matcher
import com.kamaje122.kmpeople.core.Tel
import com.kamaje122.kmpeople.data.AppSettings
import com.kamaje122.kmpeople.data.ChatRoom
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.km
import com.kamaje122.kmpeople.notion.NotionParser
import com.kamaje122.kmpeople.ui.MainActivity
import com.kamaje122.kmpeople.ui.common.When
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 一則提醒。[key] 用來記住提醒過了；[page] 是點下去要到的頁面。 */
data class Reminder(val key: String, val title: String, val text: String, val page: String)

/** KM 人脈自己發的通知。點下去直接到那個人。 */
class Alerts(private val app: KmApp) {
    private val nm = app.getSystemService(NotificationManager::class.java)
    private val prefs = app.getSharedPreferences("km_alerts", Context.MODE_PRIVATE)

    fun allowed(): Boolean = nm.areNotificationsEnabled()

    fun start() {
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        nm.createNotificationChannels(listOf(
            NotificationChannel(REMIND, "生日和到期提醒", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CALL, "來電是誰", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false) },
            // 走「鬧鐘」音量，勿擾模式開著也聽得到
            NotificationChannel(VIP, "重要聯絡人（安靜時段）", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true); setSound(sound, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()) },
        ))
        next()
    }

    private fun post(id: String, channel: String, title: String, text: String, page: String, f: Notification.Builder.() -> Unit = {}) {
        if (!allowed()) return
        val open = Intent(app, MainActivity::class.java).setAction(MainActivity.OPEN).putExtra(MainActivity.PAGE, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val tap = PendingIntent.getActivity(app, id.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify(id, 1, Notification.Builder(app, channel).setSmallIcon(R.drawable.ic_chat).setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(tap).setAutoCancel(true).apply(f).build())
    }

    // ── 每天早上九點 ──

    fun next(now: LocalDateTime = LocalDateTime.now()) {
        val at = now.toLocalDate().atTime(NINE).let { if (it.isAfter(now)) it else it.plusDays(1) }
        alarm(app, DAILY, at)
    }

    private val once = Mutex()

    /** 九點的鬧鐘和開機後的補提醒可能同時來，一次只跑一個，不然會重複提醒 */
    suspend fun daily(today: LocalDate = LocalDate.now()): Int = once.withLock {
        val list = due(app.db.dao().people(), app.settings.current, today); val told = prefs.getStringSet("told", emptySet())!!
        val fresh = list.filter { it.key !in told }; if (!allowed()) return@withLock 0
        fresh.forEach { post(it.key, REMIND, it.title, it.text, it.page) }
        // 只記還會再出現的，不然會越記越多
        prefs.edit().putStringSet("told", list.mapTo(HashSet()) { it.key }).putLong("day", today.toEpochDay()).apply()
        fresh.size
    }

    /** 手機九點時關機的話，開機後補一次 */
    fun catchUp(now: LocalDateTime = LocalDateTime.now()) { if (now.toLocalTime() >= NINE && prefs.getLong("day", 0) != now.toLocalDate().toEpochDay()) app.scope.launch { daily(now.toLocalDate()) } }

    // ── 來電 ──

    private var last = "" to 0L

    /** 電話或通話 App 的「來電」通知：在通訊錄裡就再發一張，點下去看他的資料。 */
    fun ringing(sbn: StatusBarNotification) {
        val n = sbn.notification; if (n.category != Notification.CATEGORY_CALL || !app.settings.current.callNotice) return
        val dialer = sbn.packageName in DIALERS || sbn.packageName == app.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        val platform = Platform.ofPackage(sbn.packageName); if (!dialer && platform == null) return
        val x = n.extras ?: return; val words = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_BIG_TEXT).mapNotNull { x.getCharSequence(it)?.toString()?.trim()?.ifEmpty { null } }
        if (!incoming(words, x.getInt("android.callType", 0))) return
        app.scope.launch {
            val p = caller(words, platform, app.db.dao().people(), app.db.dao().rooms()) ?: return@launch
            synchronized(this@Alerts) { val now = System.currentTimeMillis(); if (last.first == p.id && now - last.second < 60_000) return@launch; last = p.id to now }
            val about = listOf(p.job, p.tagList.take(2).joinToString("・"), app.marks.of(p.id).warn.let { if (it.isEmpty()) "" else "⚠️ $it" }).filter { it.isNotEmpty() }.joinToString("・")
            post("call", CALL, "📞 ${p.name} 來電", (if (about.isEmpty()) "" else "$about\n") + "點這裡看他的資料，不用掛電話", "profile/${p.id}") { setTimeoutAfter(120_000) }
        }
    }

    // ── 安靜時段的重要聯絡人 ──

    fun message(room: ChatRoom, sender: String, text: String) {
        val key = room.personId ?: room.id; val m = app.marks.of(key, listOf(room.id))
        if (!m.vip || !app.quiet.inside()) return
        post("vip$key", VIP, "⭐ " + if (room.isGroup) room.name else sender.ifEmpty { room.name }, if (app.settings.current.locked) "傳來一則訊息" else text.take(200), "chat/$key")
    }

    fun wipe() { nm.cancelAll(); prefs.edit().clear().apply() }

    companion object {
        const val DAILY = "com.kamaje122.kmpeople.DAILY"
        const val QUIET = "com.kamaje122.kmpeople.QUIET"
        private const val REMIND = "remind"
        private const val CALL = "call"
        private const val VIP = "vip"
        private val NINE = LocalTime.of(9, 0)
        private val DIALERS = setOf("com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer", "com.samsung.android.incallui", "com.android.incallui", "com.android.phone", "com.android.server.telecom", "com.asus.asusincallui", "com.coloros.phonemanager", "com.vivo.incallui")
        private val INCOMING = Regex("來電|incoming|ringing|打電話給你", RegexOption.IGNORE_CASE)
        private val OTHER = Regex("未接|missed|通話中|ongoing|正在撥|撥號中|撥打中|calling|dialing|結束|ended", RegexOption.IGNORE_CASE)

        /** [type]：Android 12 以上會說是哪一種，1 是來電 */
        fun incoming(words: List<String>, type: Int) = type == 1 || type == 0 && words.any(INCOMING::containsMatchIn) && words.none(OTHER::containsMatchIn)

        fun caller(words: List<String>, platform: Platform?, people: List<Person>, rooms: List<ChatRoom>): Person? {
            val alive = people.filter { !it.child && !it.gone }
            for (w in words) {
                Tel.only(w)?.let { n -> alive.filter { p -> p.accounts(Platform.SMS).any { n in Tel.all(it) } }.singleOrNull()?.let { return it } }
                if (platform != null) rooms.filter { it.platform == platform.id && it.name == w && !it.isGroup }.mapNotNull { it.personId }.distinct().singleOrNull()?.let { id -> alive.firstOrNull { it.id == id } }?.let { return it }
                val k = Matcher.clean(w); if (k.length >= 2) alive.filter { p -> k == Matcher.clean(p.name) || k == Matcher.clean(p.realName) }.singleOrNull()?.let { return it }
            }
            return null
        }

        /** 今天該提醒的：明天生日的人、快到期的日期 */
        fun due(people: List<Person>, s: AppSettings, today: LocalDate): List<Reminder> = people.filter { !it.child && !it.gone }.flatMap { p ->
            buildList {
                if (s.birthdayNotice) When.birthday(p.birthday, today)?.takeIf { it.first == 1 }?.let { (_, age) -> add(Reminder("b|${p.id}|${today.year}-${today.dayOfYear}", "🎂 明天是 ${p.name} 生日", "滿 $age 歲。點這裡打開聊天室", "chat/${p.id}")) }
                if (s.dueFields.isNotEmpty()) NotionParser.fromJson(p.fields).filter { it.type == "date" && it.name in s.dueFields }.forEach { f ->
                    val d = runCatching { LocalDate.parse(f.value.take(10)) }.getOrNull() ?: return@forEach; val left = ChronoUnit.DAYS.between(today, d)
                    if (left in 0..s.dueDays.toLong()) add(Reminder("d|${p.id}|${f.name}|$d", "⏰ ${p.name}・${f.name}", (if (left == 0L) "就是今天" else "還有 $left 天") + "（${d.monthValue}/${d.dayOfMonth}）。點這裡看資料", "profile/${p.id}"))
                }
            }
        }

        fun intent(c: Context, action: String): PendingIntent = PendingIntent.getBroadcast(c, 0, Intent(c, AlarmReceiver::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        fun alarm(c: Context, action: String, at: LocalDateTime) {
            val am = c.getSystemService(AlarmManager::class.java); val ms = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(); val pi = intent(c, action)
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val app = c.km
        if (i.action == Alerts.QUIET) { app.quiet.check(); return }
        if (i.action != Alerts.DAILY) return
        val wait = goAsync()
        app.scope.launch { try { app.alerts.next(); app.alerts.daily() } finally { wait.finish() } }
    }
}
