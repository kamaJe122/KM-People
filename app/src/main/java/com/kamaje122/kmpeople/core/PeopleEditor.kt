package com.kamaje122.kmpeople.core

import com.kamaje122.kmpeople.KmApp
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.notion.NotionApi
import com.kamaje122.kmpeople.notion.NotionException
import com.kamaje122.kmpeople.notion.NotionFields
import com.kamaje122.kmpeople.notion.NotionParser
import com.kamaje122.kmpeople.notion.Prop
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.net.URLDecoder

typealias Values = Map<String, List<String>>

/** 編輯畫面需要的一切。[props] 是資料庫的欄位；[now] 是 Notion 上現在的內容；[styled] 是有粗體、連結的格子。 */
class Sheet(val props: List<Prop>, val now: Values, val styled: Set<String>)

/** 打開之後，Notion 上的同一格又被改過：欄位 → 現在的內容 */
class ChangedElsewhere(val now: Values) : Exception()

/** 上一次新增做到哪裡：送出前就已經存在的同名頁面。斷線重試時靠它認出「其實已經新增好了」。 */
class Attempt(val name: String, val before: Set<String>)

/** 手機 → Notion。所有會改到 Notion 的動作都在這裡，只在使用者按下確認後執行。 */
class PeopleEditor(private val app: KmApp) {
    /** 斷線後等多久再去確認有沒有新增成功；測試時調短 */
    var settle = 1_500L
    private val db: String get() = app.settings.current.notionDb.ifEmpty { throw NotionException("還沒連接 Notion") }

    /** @param id 空字串代表要新增一個人 */
    suspend fun open(id: String): Sheet = coroutineScope {
        val api = app.sync.api()
        val props = async { api.props(db) }
        val page = if (id.isEmpty()) null else api.page(id).alive()
        val all = props.await()
        val now = HashMap<String, List<String>>(); val styled = HashSet<String>()
        if (page != null) for (p in all.filter { it.editable }) {
            val o = full(api, id, page, p) ?: continue
            now[p.name] = NotionFields.read(o)
            if (NotionFields.styled(o)) styled += p.name
        }
        Sheet(all, now, styled)
    }

    /**
     * 只送改過的那幾格。
     * @param before 打開時看到的內容；@param after 改過的格子
     * @throws ChangedElsewhere 這段時間有人在 Notion 改了同一格
     */
    suspend fun save(id: String, props: List<Prop>, before: Values, after: Values) {
        val api = app.sync.api(); val page = api.page(id).alive(); val edited = props.filter { it.name in after }
        val clash = HashMap<String, List<String>>()
        for (p in edited) {
            val o = full(api, id, page, p) ?: throw NotionException("Notion 上的「${p.name}」欄位剛剛被改名或刪掉了，請回上一頁重新打開")
            val now = NotionFields.clean(p, NotionFields.read(o))
            if (now != NotionFields.clean(p, before[p.name].orEmpty()) && now != NotionFields.clean(p, after.getValue(p.name))) clash[p.name] = now
        }
        if (clash.isNotEmpty()) throw ChangedElsewhere(clash)
        keep(api.update(id, body(edited, after)))
    }

    /** @param last 上一次沒確定成功的紀錄；@param remember 送出前先記下來 @return 新的人的代號 */
    suspend fun create(props: List<Prop>, after: Values, last: Attempt?, remember: (Attempt) -> Unit): String {
        val api = app.sync.api(); val title = props.first { it.type == "title" }
        val name = NotionFields.clean(title, after[title.name].orEmpty()).firstOrNull() ?: throw NotionException("要有名稱才能新增")
        val filled = props.filter { NotionFields.clean(it, after[it.name].orEmpty()).isNotEmpty() }; val body = body(filled, after)
        // 上次其實已經新增好了的話，把內容補上就好，不要再多一個人
        if (last != null) (api.named(db, last.name) - last.before).firstOrNull()?.let { return keep(api.update(it, body)) }
        val now = last?.takeIf { it.name == name } ?: Attempt(name, api.named(db, name)).also(remember)
        repeat(2) { i ->
            try { return keep(api.create(db, body)) } catch (e: NotionException) {
                if (!e.unsure) throw e
                delay(settle)
                val made = try { (api.named(db, now.name) - now.before).firstOrNull() } catch (_: NotionException) { throw NotionException("${e.message}。還不確定有沒有新增成功，連上網路後再按一次「存到 Notion」，會先檢查，不會變成兩個人") }
                if (made != null) return keep(api.update(made, body))
                if (i == 1) throw NotionException("${e.message}。這個人還沒有新增，請再按一次")
            }
        }
        error("")
    }

    /** 在資料庫新增一個欄位。 @return 更新後的所有欄位 */
    suspend fun addField(name: String, type: String): List<Prop> {
        val api = app.sync.api(); val n = name.trim()
        if (n.isEmpty()) throw NotionException("欄位要有名稱")
        // 名稱或代號撞到舊欄位，Notion 會把舊欄位改掉，所以一定要先擋下來
        val same = api.props(db).firstOrNull { it.name.trim().equals(n, true) || it.id == n || runCatching { URLDecoder.decode(it.id, "UTF-8") }.getOrNull() == n }
        if (same != null) throw NotionException(if (same.name.trim().equals(n, true)) "已經有「${same.name}」這個欄位了" else "「$n」這個名稱不能用，請換一個")
        return try { api.addField(db, n, type) } catch (e: NotionException) {
            if (!e.unsure) throw e
            delay(settle); api.props(db).takeIf { l -> l.any { it.name == n && it.type == type } } ?: throw e
        }
    }

    /**
     * 填他在某個平台的帳號；通訊錄還沒有這一格的話，先在 Notion 新增欄位。
     * 每個平台可以有好幾個帳號，第二個放在「Instagram 2」這種欄位，一格一個，在 Notion 裡才點得開。
     * @param before 畫面上原本看到的內容 @param extra 再多加一個，不動原本的 @throws ChangedElsewhere Notion 上已經是別的內容
     */
    suspend fun saveAccount(id: String, p: Platform, before: String, value: String, extra: Boolean = false) {
        fun List<Prop>.slots() = (if (p == Platform.SMS) filter { NotionParser.isPhone(it.name, it.type) }.ifEmpty { listOfNotNull(firstOrNull { it.type == "phone_number" && NotionParser.platformOf(it.name, it.type) == null && !NotionParser.isOthers(it.name) }) } else filter { NotionParser.platformOf(it.name, it.type) == p }).sortedBy { NotionParser.slot(it.name) }
        val type = when (p) { Platform.SMS -> "phone_number"; Platform.WHATSAPP -> "rich_text"; else -> "url" }
        val api = app.sync.api(); val new = value.trim(); val old = before.trim(); var props = api.props(db)
        if (props.slots().isEmpty()) props = addField(p.field, type)
        val page = api.page(id).alive().optJSONObject("properties")
        val now = props.slots().associateWith { f -> page?.optJSONObject(f.name)?.let(NotionFields::read)?.firstOrNull().orEmpty() }
        fun same(a: String, b: String) = if (p == Platform.SMS || p == Platform.WHATSAPP) Tel.only(a)?.let { it == Tel.only(b) } ?: (a == b) else Matcher.account(a).equals(Matcher.account(b), true)
        if (new.isNotEmpty() && now.values.flatMap(Person::split).any { it != old && same(it, new) && !same(old, new) }) throw NotionException("他已經有「$new」這個帳號了")
        suspend fun put(f: Prop, was: String, v: String) { save(id, listOf(f), mapOf(f.name to listOf(was)), mapOf(f.name to listOf(v))); app.recorder.rematch() }
        if (extra) {
            now.entries.firstOrNull { it.value.isEmpty() }?.let { return put(it.key, "", new) }
            val name = generateSequence(2) { it + 1 }.map { "${p.field} $it" }.first { n -> props.none { it.name.trim().equals(n, true) } }
            val f = addField(name, type).firstOrNull { it.name == name } ?: throw NotionException("「$name」欄位沒有新增成功，請再按一次")
            return put(f, "", new)
        }
        // 找到原本那個帳號在哪一格；一格填了好幾個的話，只換掉那一個
        val hit = now.entries.firstOrNull { old.isNotEmpty() && old in Person.split(it.value) }
        if (hit != null) { val all = Person.split(hit.value); return put(hit.key, hit.value, if (all.size == 1) new else all.map { if (it == old) new else it }.filter { it.isNotEmpty() }.joinToString("、")) }
        if (old.isNotEmpty() && now.size > 1) throw NotionException("Notion 上已經沒有「$old」這個帳號了，請回上一頁重看")
        put(now.keys.first(), before, new)
    }

    /** 這兩筆是同一個人時，[drop] 有、[keep] 空著的格子 */
    private fun blanks(keep: Sheet, drop: Sheet): Values = drop.now.filter { (k, v) -> v.isNotEmpty() && keep.now[k].isNullOrEmpty() && drop.props.any { it.name == k && it.type != "title" } }
    suspend fun missing(keep: String, drop: String): List<String> = blanks(open(keep), open(drop)).keys.toList()

    /** 重複的兩筆只留 [keep]：空的格子先用另一筆補上，聊天室移過來，再把 [drop] 丟進 Notion 的垃圾桶。 */
    suspend fun merge(keep: String, drop: String) {
        val a = open(keep); val b = open(drop); val add = blanks(a, b)
        if (add.isNotEmpty()) save(keep, a.props, a.now, add)
        app.sync.api().trash(drop)
        val dao = app.db.dao(); dao.rooms().filter { it.personId == drop }.forEach { app.recorder.assign(it.id, keep) }
        dao.person(drop)?.let { dao.upsertPeople(listOf(it.copy(gone = true))) }
        app.marks.change { m -> val old = m[drop]; val moved = if (old == null) m else m - drop + (keep to (m[keep]?.with(old) ?: old)); moved.mapValues { (_, v) -> if (v.kin.none { it.id == drop }) v else v.copy(kin = v.kin.map { if (it.id == drop) it.copy(id = keep) else it }.distinctBy { it.id }) } }
    }

    private fun body(props: List<Prop>, v: Values) = JSONObject().apply { props.forEach { put(it.name, NotionFields.write(it, v[it.name].orEmpty())) } }

    private fun JSONObject.alive(): JSONObject = if (optBoolean("in_trash") || optBoolean("archived")) throw NotionException("這個人在 Notion 已經被刪掉了") else this

    /** 頁面最多只給 25 個關聯；沒拿齊就存回去，會把其他的弄丟。 */
    private suspend fun full(api: NotionApi, page: String, o: JSONObject, p: Prop): JSONObject? {
        val v = o.optJSONObject("properties")?.optJSONObject(p.name)?.takeIf { it.optString("type") == p.type } ?: return null
        val list = v.optJSONArray(p.type) ?: return v
        if (p.type !in setOf("relation", "people", "rich_text", "title") || (!v.optBoolean("has_more") && list.length() < 25)) return v
        return api.items(page, v.getString("id"))
    }

    /** Notion 存好之後，手機裡的通訊錄也馬上換成新的。 */
    private suspend fun keep(page: JSONObject): String {
        val names = app.db.dao().people().associate { it.id to it.name }
        NotionParser.one(page, names, SecretBox::seal)?.let { app.sync.put(it) }
        return NotionParser.id(page.getString("id"))
    }
}
