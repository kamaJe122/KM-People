package com.kamaje122.kmpeople.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.notify.ListenerService

/** 手機系統的權限和設定頁。 */
object Phone {
    fun hasAccess(c: Context): Boolean = c.packageName in NotificationManagerCompat.getEnabledListenerPackages(c)
    fun installed(c: Context, p: Platform): Boolean = p.packages.any { pkg -> runCatching { c.packageManager.getPackageInfo(pkg, 0) }.isSuccess }

    private const val KM_CALENDAR = "io.github.kamaje122.calwidget"
    fun hasCalendar(c: Context): Boolean = runCatching { c.packageManager.getPackageInfo(KM_CALENDAR, 0) }.isSuccess

    /** 打開 KM 行事曆的「同步更新」（金鑰在那一頁）。要用它宣告過的入口，Android 13 以上才不會擋；舊版沒有這個入口就只打開 App。 */
    fun openCalendarKey(c: Context): Boolean = ReplyHub.start(c, Intent(Intent.ACTION_VIEW, Uri.parse("kmcal://oauthdone")).setPackage(KM_CALENDAR)) ||
        c.packageManager.getLaunchIntentForPackage(KM_CALENDAR)?.let { ReplyHub.start(c, it) } == true

    /** 直接跳到本 App 的通知讀取開關 */
    fun openAccess(c: Context) {
        if (Build.VERSION.SDK_INT >= 30 && ReplyHub.start(c, Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(c, ListenerService::class.java).flattenToString()))) return
        ReplyHub.start(c, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    fun appInfo(c: Context) = ReplyHub.start(c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))
    fun ignoresBattery(c: Context): Boolean = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
    fun openBattery(c: Context) = ReplyHub.start(c, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    fun canInstallPackages(c: Context): Boolean = c.packageManager.canRequestPackageInstalls()
    fun installPermissionIntent(c: Context): Intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun view(c: Context, uri: String) = ReplyHub.start(c, Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
    /** 只打開撥號畫面，不會直接撥出去 */
    fun dial(c: Context, n: String) = ReplyHub.start(c, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", Tel.dial(n), null)))
    fun sms(c: Context, n: String) = ReplyHub.start(c, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", Tel.dial(n).substringBefore(','), null)))
    fun mail(c: Context, a: String) = ReplyHub.start(c, Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", a, null)))
    fun map(c: Context, a: String) = view(c, "geo:0,0?q=" + Uri.encode(a))

    /** 各品牌省電設定的位置 */
    fun batteryGuide(brand: String = Build.MANUFACTURER): Pair<String, List<String>> = when (brand.lowercase()) {
        "samsung" -> "三星" to listOf("設定 → 電池 → 背景使用限制", "打開「永不進入休眠的應用程式」", "按右上角 ＋，加入 KM 人脈")
        "xiaomi", "redmi", "poco" -> "小米／紅米／POCO" to listOf("長按 KM 人脈圖示 → 應用程式資訊", "打開「自動啟動」", "省電策略 → 選「無限制」")
        "oppo", "realme", "oneplus" -> "OPPO／realme／一加" to listOf("設定 → 應用程式 → KM 人脈 → 電池用量", "打開「允許背景活動」和「允許自動啟動」")
        "vivo", "iqoo" -> "vivo" to listOf("設定 → 電池 → 背景耗電管理", "KM 人脈 → 選「允許背景高耗電」")
        "huawei", "honor" -> "華為／榮耀" to listOf("設定 → 應用程式 → 應用程式啟動管理", "把 KM 人脈的「自動管理」關掉，三個開關都打開")
        "asus" -> "華碩" to listOf("設定 → 電池 → 自動啟動管理", "打開 KM 人脈")
        "sony" -> "Sony" to listOf("設定 → 電池 → STAMINA 模式", "把 KM 人脈加入例外")
        else -> "你的手機" to listOf("設定 → 應用程式 → KM 人脈 → 電池", "選「無限制」（或「不最佳化」）")
    }
}
