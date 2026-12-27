package com.kamaje122.kmpeople.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class AppSettings(
    val setupDone: Boolean = false,
    /** 0 跟著手機、1 淺色、2 深色 */
    val theme: Int = 0,
    val fontScale: Float = 1f,
    // Notion
    val notionDb: String = "",
    val notionDbName: String = "",
    val lastSync: Long = 0,
    /** 幾小時自動同步一次；0 = 只手動 */
    val syncHours: Int = 6,
    // 通知紀錄
    val off: Set<String> = emptySet(),
    val groups: Boolean = true,
    val activity: Boolean = true,
    val autoMatch: Boolean = true,
    // 隱私
    val pinHash: String = "",
    val biometric: Boolean = true,
    val lockAfterSec: Int = 30,
    val secureScreen: Boolean = false,
    // 資料：0 = 永久保留
    val keepDays: Int = 0,
    // 匯入 LINE：我在 LINE 的名字；匯入後順便存到雲端硬碟
    val lineName: String = "",
    val drive: Boolean = true,
    /** 把通知帶來的照片存下來 */
    val media: Boolean = true,
    /** 從 Beeper 讀完整對話 */
    val beeper: Boolean = false,
    // 自動備份到 Google 雲端：開關、帳號、資料夾、這次安裝的代號、上次成功、上次為什麼失敗、要不要重新登入
    val cloud: Boolean = false,
    val cloudMail: String = "",
    val cloudDir: String = "",
    val cloudId: String = "",
    val cloudAt: Long = 0,
    val cloudWhy: String = "",
    val cloudLogin: Boolean = false,
    // 更新
    val autoUpdate: Boolean = true,
    val lastUpdateCheck: Long = 0,
) {
    val locked: Boolean get() = pinHash.isNotEmpty()

    fun toJson() = JSONObject().apply {
        put("setupDone", setupDone); put("theme", theme); put("fontScale", fontScale.toDouble())
        put("notionDb", notionDb); put("notionDbName", notionDbName); put("lastSync", lastSync); put("syncHours", syncHours)
        put("off", JSONArray(off.toList())); put("groups", groups); put("activity", activity); put("autoMatch", autoMatch)
        put("pinHash", pinHash); put("biometric", biometric); put("lockAfterSec", lockAfterSec); put("secureScreen", secureScreen)
        put("keepDays", keepDays); put("lineName", lineName); put("drive", drive)
        put("media", media); put("beeper", beeper); put("cloud", cloud); put("cloudMail", cloudMail); put("cloudDir", cloudDir); put("cloudId", cloudId); put("cloudAt", cloudAt); put("cloudWhy", cloudWhy); put("cloudLogin", cloudLogin)
        put("autoUpdate", autoUpdate); put("lastUpdateCheck", lastUpdateCheck)
    }

    companion object {
        fun fromJson(o: JSONObject): AppSettings {
            val d = AppSettings()
            return AppSettings(
                o.optBoolean("setupDone"), o.optInt("theme").coerceIn(0, 2), o.optDouble("fontScale", 1.0).toFloat().coerceIn(.8f, 1.6f),
                o.optString("notionDb"), o.optString("notionDbName"), o.optLong("lastSync"), o.optInt("syncHours", d.syncHours).coerceIn(0, 168),
                o.optJSONArray("off")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: d.off,
                o.optBoolean("groups", true), o.optBoolean("activity", true), o.optBoolean("autoMatch", true),
                o.optString("pinHash"), o.optBoolean("biometric", true), o.optInt("lockAfterSec", d.lockAfterSec).coerceIn(0, 3600), o.optBoolean("secureScreen"),
                o.optInt("keepDays").coerceAtLeast(0), o.optString("lineName"), o.optBoolean("drive", true),
                o.optBoolean("media", true), o.optBoolean("beeper"), o.optBoolean("cloud"), o.optString("cloudMail"), o.optString("cloudDir"), o.optString("cloudId"), o.optLong("cloudAt"), o.optString("cloudWhy"), o.optBoolean("cloudLogin"),
                o.optBoolean("autoUpdate", true), o.optLong("lastUpdateCheck"),
            )
        }
    }
}

class SettingsStore(c: Context) {
    private val prefs = c.getSharedPreferences("km_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(runCatching { AppSettings.fromJson(JSONObject(prefs.getString("json", "{}")!!)) }.getOrDefault(AppSettings()))
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val current: AppSettings get() = _state.value

    @Synchronized
    fun update(f: (AppSettings) -> AppSettings) {
        val n = f(_state.value); if (n == _state.value) return
        prefs.edit().putString("json", n.toJson().toString()).apply()
        _state.value = n
    }
}
