package com.kamaje122.kmpeople.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** 常用回覆。訊息裡有 [keys] 其中一個字（用空格隔開）時，會自己跳出來。 */
data class Quick(val text: String, val keys: String = "") {
    val words: List<String> get() = keys.split(' ', '　', '、', ',', '，').filter { it.isNotBlank() }
}

/** 一種班別和它的睡覺時段（從午夜算起的分鐘）。[to] 比 [from] 早就是跨過午夜。 */
data class Shift(val name: String, val from: Int, val to: Int) {
    fun has(minute: Int) = if (from == to) false else if (from < to) minute in from until to else minute >= from || minute < to
}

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
    // 聊天的小工具：常用回覆、分類的順序、留下來的搜尋、輸入框上面那一排按鈕、連結要不要讀標題
    val replies: List<Quick> = REPLIES,
    val folders: List<String> = emptyList(),
    val searches: List<String> = emptyList(),
    val quickRow: Boolean = true,
    val linkTitles: Boolean = true,
    /** 通訊錄照哪個欄位分組；空的 = 照姓氏 */
    val groupBy: String = "",
    // 提醒：生日前一天、哪些日期欄位、提早幾天、來電是誰
    val birthdayNotice: Boolean = true,
    val dueFields: Set<String> = emptySet(),
    val dueDays: Int = 30,
    val callNotice: Boolean = true,
    // 安靜時段：現在是哪一班（空的 = 不安靜）
    val shift: String = "",
    val shifts: List<Shift> = SHIFTS,
    /** LINE 無障礙自動搜尋：找到完全同名的聊天室就直接點進去 */
    val lineAutoEnter: Boolean = true,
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
        put("quickRow", quickRow); put("linkTitles", linkTitles); put("groupBy", groupBy)
        put("birthdayNotice", birthdayNotice); put("dueFields", JSONArray(dueFields.toList())); put("dueDays", dueDays); put("callNotice", callNotice)
        put("shift", shift); put("shifts", JSONArray(shifts.map { JSONObject().put("n", it.name).put("a", it.from).put("b", it.to) }))
        put("lineAutoEnter", lineAutoEnter)
        own().let { o -> o.keys().forEach { put(it, o.get(it)) } }
    }

    /** 使用者自己打的東西：會跟著備份走 */
    fun own() = JSONObject().put("replies", JSONArray(replies.map { JSONObject().put("t", it.text).put("k", it.keys) })).put("folders", JSONArray(folders)).put("searches", JSONArray(searches))

    companion object {
        val REPLIES = listOf(Quick("好的，沒問題"), Quick("稍後回覆你"), Quick("今天客滿了", "訂位 有位"), Quick("謝謝你"))
        val SHIFTS = listOf(Shift("白班", 23 * 60, 7 * 60), Shift("小夜", 2 * 60, 10 * 60), Shift("大夜", 9 * 60, 17 * 60))
        private fun JSONArray?.strings() = this?.let { a -> (0 until a.length()).map { a.getString(it) } }
        private fun JSONArray?.objects() = this?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        fun replies(o: JSONObject) = o.optJSONArray("replies").objects()?.map { Quick(it.getString("t"), it.optString("k")) }
        fun folders(o: JSONObject) = o.optJSONArray("folders").strings()
        fun searches(o: JSONObject) = o.optJSONArray("searches").strings()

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
                replies(o) ?: d.replies, folders(o) ?: d.folders, searches(o) ?: d.searches, o.optBoolean("quickRow", true), o.optBoolean("linkTitles", true), o.optString("groupBy"),
                o.optBoolean("birthdayNotice", true), o.optJSONArray("dueFields").strings()?.toSet() ?: d.dueFields, o.optInt("dueDays", d.dueDays).coerceIn(1, 365), o.optBoolean("callNotice", true),
                o.optString("shift"), o.optJSONArray("shifts").objects()?.map { Shift(it.getString("n"), it.getInt("a"), it.getInt("b")) } ?: d.shifts,
                o.optBoolean("lineAutoEnter", true),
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
