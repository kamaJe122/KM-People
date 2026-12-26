package com.kamaje122.kmpeople.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kamaje122.kmpeople.core.Attempt
import com.kamaje122.kmpeople.core.ChangedElsewhere
import com.kamaje122.kmpeople.core.Sheet
import com.kamaje122.kmpeople.core.Values
import com.kamaje122.kmpeople.notion.NotionException
import com.kamaje122.kmpeople.notion.NotionFields
import com.kamaje122.kmpeople.notion.Prop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * 編輯到一半的狀態，放在 ViewModel 裡：轉螢幕、上鎖、跳去別的 App 複製電話再回來，打好的字都還在。
 * [id] 空字串代表新增一個人；[room] 有值時，新增完會把那間聊天室直接歸給他。
 */
@Stable
class EditSession(private val vm: MainViewModel, val id: String, private val room: String) {
    var sheet by mutableStateOf<Sheet?>(null); private set
    var loading by mutableStateOf(false); private set
    var saving by mutableStateOf(false); private set
    var error by mutableStateOf<NotionException?>(null)
    var clash by mutableStateOf<Values?>(null)
    /** 存好之後的人；畫面看到就離開 */
    var done by mutableStateOf(""); private set
    /** 動過的格子，照使用者打的原樣（打到一半的空格、小數點都要留著）；意思有沒有變要看 [edited] */
    val after = mutableStateMapOf<String, List<String>>()
    /** 剛剛才新增的欄位，排在最上面 */
    val added = mutableStateListOf<String>()
    /** 關聯和人員的代號 → 名字 */
    val names = mutableStateMapOf<String, String>()
    private var attempt: Attempt? = null
    private var firstName = ""

    val isNew: Boolean get() = id.isEmpty()
    val changed: List<Prop> get() = sheet?.props.orEmpty().filter(::edited)
    val problems: List<Pair<Prop, String>> get() = changed.map { it to NotionFields.problem(it, after.getValue(it.name)) }.filter { it.second.isNotEmpty() }
    fun value(p: Prop): List<String> = after[p.name] ?: before(p)
    fun before(p: Prop): List<String> = sheet?.now?.get(p.name).orEmpty()

    fun edited(p: Prop): Boolean = after[p.name]?.let { NotionFields.clean(p, it) != NotionFields.clean(p, before(p)) } == true

    fun set(p: Prop, v: List<String>) { if (v == before(p)) after.remove(p.name) else after[p.name] = v }

    fun load(name: String = "") {
        if (loading) return
        loading = true; error = null; if (name.isNotEmpty()) firstName = name
        run({ vm.km.editor.open(id) }, { loading = false }) { s ->
            sheet = s
            if (firstName.isNotEmpty() && after.isEmpty()) s.props.firstOrNull { it.type == "title" }?.let { set(it, listOf(firstName)) }
        }
    }

    /** @param force 別人剛改過同一格，使用者選擇蓋過去 */
    fun save(force: Boolean = false) {
        val s = sheet ?: return; if (saving) return
        val before = s.now + if (force) clash.orEmpty() else emptyMap()
        val now = changed.associate { it.name to after.getValue(it.name) }
        saving = true; error = null; clash = null
        run({
            val who = if (isNew) vm.km.editor.create(s.props, now, attempt) { attempt = it } else { vm.km.editor.save(id, s.props, before, now); id }
            if (room.isNotEmpty()) vm.km.recorder.assign(room, who) else if (isNew) vm.km.recorder.rematch()
            // 等通訊錄真的看得到這個人再離開，不然下一頁會以為他不存在
            withTimeoutOrNull(5_000) { vm.home.first { who in it.byId } }
            who
        }, { saving = false }) { who ->
            done = who
            // 關聯是雙向的，另一邊的人也會跟著變；重新讀一次才會一致
            if (s.props.any { it.type == "relation" && it.name in now }) vm.syncNow()
        }
    }

    /** 新增欄位成功後，不用重新打開就能填。 */
    fun fieldAdded(props: List<Prop>, name: String) { sheet = sheet?.let { Sheet(props, it.now, it.styled) }; added.remove(name); added.add(0, name) }

    private fun <T> run(work: suspend () -> T, end: () -> Unit, ok: (T) -> Unit) {
        vm.km.scope.launch {
            val r = try { Result.success(work()) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
            withContext(Dispatchers.Main) {
                end()
                r.onSuccess(ok).onFailure { e ->
                    when (e) { is ChangedElsewhere -> clash = e.now; is NotionException -> error = e; else -> error = NotionException("發生問題（${e.javaClass.simpleName}），沒有存成功") }
                }
            }
        }
    }

    // ── 手機把 App 關掉再打開時，靠這串字接回來 ──
    fun draft(): String = if (after.isEmpty() && attempt == null) "" else JSONObject().put("v", JSONObject().apply { after.forEach { (k, v) -> put(k, JSONArray(v)) } })
        .put("n", attempt?.name).put("b", attempt?.let { JSONArray(it.before.toList()) }).put("a", JSONArray(added.toList())).toString()

    fun restore(s: String) {
        if (s.isEmpty() || after.isNotEmpty() || sheet != null) return
        runCatching {
            fun list(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
            val o = JSONObject(s); val v = o.getJSONObject("v")
            v.keys().forEach { after[it] = list(v.getJSONArray(it)) }; added += list(o.optJSONArray("a"))
            if (o.has("n")) attempt = Attempt(o.getString("n"), list(o.optJSONArray("b")).toSet())
        }
    }
}
