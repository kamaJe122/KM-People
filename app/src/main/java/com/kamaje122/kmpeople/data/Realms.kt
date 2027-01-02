package com.kamaje122.kmpeople.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/** 領域的三種畫面：列表（一行一間）、圖像（一行兩間大頭貼）、白板（自己拖位置）。 */
enum class RealmMode(val id: String, val label: String, val icon: String) {
    LIST("list", "列表", "☰"),
    GRID("grid", "圖像", "🖼"),
    BOARD("board", "白板", "📌");

    companion object {
        fun of(id: String): RealmMode = entries.firstOrNull { it.id == id } ?: LIST
    }
}

/** 白板模式裡，某間聊天室擺在畫布上的座標（單位 dp）。 */
data class Spot(val x: Float, val y: Float)

/**
 * 一個「領域」：使用者自訂的一組聊天室空間。
 * 同一間聊天室可以同時放進好幾個領域，每個領域有自己的顯示模式與白板擺放位置。
 */
data class Realm(
    val id: String,
    val name: String,
    val emoji: String = "🌐",
    val mode: RealmMode = RealmMode.LIST,
    /** 放進來的聊天室代號（人的代號或聊天室代號） */
    val members: List<String> = emptyList(),
    /** 白板模式裡的座標：聊天室代號 → 位置 */
    val spots: Map<String, Spot> = emptyMap(),
) {
    fun spotOf(key: String, index: Int): Spot = spots[key] ?: defaultSpot(index)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("emoji", emoji)
        put("mode", mode.id)
        put("members", JSONArray(members))
        if (spots.isNotEmpty()) {
            put("spots", JSONObject().apply {
                spots.forEach { (k, s) ->
                    put(k, JSONObject().put("x", (s.x * 10).roundToInt() / 10.0).put("y", (s.y * 10).roundToInt() / 10.0))
                }
            })
        }
    }

    companion object {
        private val seq = AtomicLong(System.currentTimeMillis())
        val EMOJIS = listOf("🌐", "💼", "🏠", "🎮", "🎓", "🛍", "🤝", "⭐", "🔥", "🌿")

        fun newId(): String = "r" + seq.incrementAndGet().toString(36)

        /** 還沒自己拖過位置時，在白板上先排成三欄，不會全部疊在左上角。 */
        fun defaultSpot(index: Int): Spot {
            val col = index.coerceAtLeast(0) % 3
            val row = index.coerceAtLeast(0) / 3
            return Spot(16f + col * 116f, 16f + row * 128f)
        }

        fun arranged(keys: List<String>): Map<String, Spot> =
            keys.mapIndexed { i, k -> k to defaultSpot(i) }.toMap()

        fun fromJson(o: JSONObject): Realm {
            val spotsObj = o.optJSONObject("spots")
            val spots = if (spotsObj == null) emptyMap() else {
                spotsObj.keys().asSequence().mapNotNull { k ->
                    spotsObj.optJSONObject(k)?.let { s ->
                        k to Spot(s.optDouble("x", 16.0).toFloat(), s.optDouble("y", 16.0).toFloat())
                    }
                }.toMap()
            }
            val members = o.optJSONArray("members")?.let { a ->
                (0 until a.length()).map { a.getString(it) }.filter { it.isNotEmpty() }.distinct()
            }.orEmpty()
            return Realm(
                id = o.optString("id").ifEmpty { newId() },
                name = o.optString("name").ifEmpty { "未命名領域" },
                emoji = o.optString("emoji").ifEmpty { "🌐" },
                mode = RealmMode.of(o.optString("mode")),
                members = members,
                spots = spots,
            )
        }

        fun listToJson(list: List<Realm>): JSONArray = JSONArray(list.map { it.toJson() })

        fun listFromJson(a: JSONArray?): List<Realm> =
            if (a == null) emptyList() else (0 until a.length()).mapNotNull { runCatching { fromJson(a.getJSONObject(it)) }.getOrNull() }.distinctBy { it.id }

        /** 還原備份時把兩邊的領域合在一起，同代號或同名的保留成員與白板位置。 */
        fun merge(current: List<Realm>, incoming: List<Realm>): List<Realm> {
            if (incoming.isEmpty()) return current
            val out = current.toMutableList()
            for (inc in incoming) {
                val idx = out.indexOfFirst { it.id == inc.id || it.name == inc.name }
                if (idx >= 0) {
                    val old = out[idx]
                    out[idx] = old.copy(
                        members = (old.members + inc.members).distinct(),
                        spots = inc.spots + old.spots,
                    )
                } else {
                    out += inc
                }
            }
            return out
        }
    }
}

class RealmStore(
    c: Context,
    private val onSync: (realms: List<Realm>, removedIds: Set<String>) -> Unit = { _, _ -> },
) {
    private val prefs = c.getSharedPreferences("km_realms", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        runCatching { Realm.listFromJson(JSONArray(prefs.getString("json", "[]")!!)) }.getOrDefault(emptyList())
    )
    val state: StateFlow<List<Realm>> = _state.asStateFlow()
    val current: List<Realm> get() = _state.value

    @Synchronized
    fun add(name: String, emoji: String = "🌐", mode: RealmMode = RealmMode.LIST, members: List<String> = emptyList()): Realm {
        val clean = name.trim().ifEmpty { "新領域" }
        val r = Realm(Realm.newId(), clean, emoji.ifEmpty { "🌐" }, mode, members.distinct())
        save(_state.value + r)
        return r
    }

    @Synchronized
    fun edit(id: String, f: (Realm) -> Realm) {
        save(_state.value.map { if (it.id == id) f(it) else it })
    }

    @Synchronized
    fun remove(id: String) {
        save(_state.value.filterNot { it.id == id })
    }

    @Synchronized
    fun move(index: Int, delta: Int) {
        val list = _state.value.toMutableList()
        val to = index + delta
        if (index !in list.indices || to !in list.indices) return
        list.add(to, list.removeAt(index))
        save(list)
    }

    @Synchronized
    fun setMember(realmId: String, memberKey: String, on: Boolean) {
        edit(realmId) { r ->
            val next = if (on) (r.members + memberKey).distinct() else r.members - memberKey
            val spots = if (on && memberKey !in r.spots) {
                r.spots + (memberKey to Realm.defaultSpot(next.indexOf(memberKey).coerceAtLeast(0)))
            } else r.spots
            r.copy(members = next, spots = spots)
        }
    }

    @Synchronized
    fun setSpot(realmId: String, memberKey: String, spot: Spot) {
        edit(realmId) { r ->
            r.copy(spots = r.spots + (memberKey to Spot(spot.x.coerceIn(-2000f, 3000f), spot.y.coerceIn(-2000f, 3000f))))
        }
    }

    @Synchronized
    fun dropMemberEverywhere(memberKey: String) {
        save(_state.value.map { r ->
            if (memberKey !in r.members && memberKey !in r.spots) r
            else r.copy(members = r.members - memberKey, spots = r.spots - memberKey)
        })
    }

    @Synchronized
    fun change(f: (List<Realm>) -> List<Realm>) = save(f(_state.value))

    private fun save(next: List<Realm>) {
        val prev = _state.value
        if (next == prev) return
        val removed = prev.map { it.id }.toSet() - next.map { it.id }.toSet()
        prefs.edit().putString("json", Realm.listToJson(next).toString()).apply()
        _state.value = next
        onSync(next, removed)
    }
}
