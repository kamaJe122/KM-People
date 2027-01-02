package com.kamaje122.kmpeople.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** 「王小明的媽媽」：[id] 是家長在通訊錄的代號，[role] 是稱呼。記在學生那一邊。 */
data class Kin(val id: String, val role: String)

/** 使用者自己在某間聊天室做的記號。只在手機裡，不會寫進 Notion。 */
data class Mark(
    /** 分類的名稱；空的 = 沒分類 */
    val folder: String = "",
    /** 收起來時最後一則的時間；對方再傳就會自己出現 */
    val hidden: Long = 0,
    /** 說過「不用回」時最後一則的時間 */
    val done: Long = 0,
    /** 重要聯絡人：安靜時段照樣提醒 */
    val vip: Boolean = false,
    /** 「棄單 2 次」這種提醒自己的話 */
    val warn: String = "",
    /** 交件日 yyyy-MM-dd，和要交什麼 */
    val due: String = "",
    val dueWhat: String = "",
    val kin: List<Kin> = emptyList(),
    /** 點擊聊天室時預設打開哪裡：空的 = 自動、km = 留在 KM 人脈、平台代號（line/ig…）或 room:聊天室代號 */
    val openWith: String = "",
) {
    /** 聊天室後來認出是誰時，兩邊的記號合在一起 */
    fun with(o: Mark) = Mark(folder.ifEmpty { o.folder }, maxOf(hidden, o.hidden), maxOf(done, o.done), vip || o.vip, warn.ifEmpty { o.warn }, due.ifEmpty { o.due }, if (due.isEmpty()) o.dueWhat else dueWhat, kin.ifEmpty { o.kin }, openWith.ifEmpty { o.openWith })

    fun toJson() = JSONObject().apply {
        if (folder.isNotEmpty()) put("folder", folder); if (hidden > 0) put("hidden", hidden); if (done > 0) put("done", done); if (vip) put("vip", true)
        if (warn.isNotEmpty()) put("warn", warn); if (due.isNotEmpty()) put("due", due).put("dueWhat", dueWhat)
        if (kin.isNotEmpty()) put("kin", JSONArray(kin.map { JSONObject().put("id", it.id).put("role", it.role) }))
        if (openWith.isNotEmpty()) put("openWith", openWith)
    }

    companion object {
        fun fromJson(o: JSONObject) = Mark(
            o.optString("folder"), o.optLong("hidden"), o.optLong("done"), o.optBoolean("vip"), o.optString("warn"), o.optString("due"), o.optString("dueWhat"),
            o.optJSONArray("kin")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Kin(it.getString("id"), it.optString("role")) } }.orEmpty(),
            o.optString("openWith"),
        )
        fun all(o: JSONObject): Map<String, Mark> = o.keys().asSequence().associateWith { fromJson(o.getJSONObject(it)) }
        fun json(m: Map<String, Mark>) = JSONObject().apply { m.forEach { (k, v) -> put(k, v.toJson()) } }
    }
}

/** 代號（人或聊天室）→ 記號 */
class MarkStore(c: Context) {
    private val prefs = c.getSharedPreferences("km_marks", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(runCatching { Mark.all(JSONObject(prefs.getString("json", "{}")!!)) }.getOrDefault(emptyMap()))
    val state: StateFlow<Map<String, Mark>> = _state

    /** 一個人的記號，加上他的聊天室還沒認出來時做的 */
    fun of(key: String, rooms: List<String> = emptyList(), all: Map<String, Mark> = _state.value): Mark = (listOf(key) + rooms).distinct().mapNotNull { all[it] }.reduceOrNull(Mark::with) ?: NONE

    @Synchronized
    fun update(key: String, rooms: List<String> = emptyList(), f: (Mark) -> Mark) {
        val n = f(of(key, rooms)); save((_state.value - rooms.toSet() - key).let { if (n == NONE) it else it + (key to n) })
    }

    @Synchronized
    fun change(f: (Map<String, Mark>) -> Map<String, Mark>) = save(f(_state.value))

    private fun save(m: Map<String, Mark>) {
        if (m == _state.value) return
        prefs.edit().putString("json", Mark.json(m).toString()).apply(); _state.value = m
    }

    private companion object { val NONE = Mark() }
}
