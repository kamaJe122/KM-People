package com.kamaje122.kmpeople

import com.kamaje122.kmpeople.notion.NotionApi
import com.kamaje122.kmpeople.notion.each
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * 可以寫入的假 Notion。內容虛構；規則照官方格式，而且故意嚴格：
 * 格式不對就拒收、關聯一次只給 25 個、新欄位撞名真的會蓋掉舊欄位、沒打開的權限會被拒絕。
 */
class FakeWorkspace : AutoCloseable {
    class Page(val id: String, val db: String, val props: JSONObject, var edited: Int = 0, var trashed: Boolean = false)

    val schema = linkedMapOf<String, JSONObject>(); val pages = linkedMapOf<String, Page>()
    val log = mutableListOf<Pair<String, JSONObject>>()
    var powers = setOf("read", "update", "insert", "users"); var full = false
    /** 接下來符合的請求：「做完了但沒回覆」或「還沒做就斷線」 */
    var dropAfter = ""; var dropBefore = ""; var fail = ArrayDeque<Int>()
    /** 「內容存取」勾了哪些資料庫（名稱 → 代號） */
    var shared = linkedMapOf("人脈存摺" to DB)
    /** 每次收到請求、處理之前呼叫 */
    var before: (String) -> Unit = {}
    private val socket = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
    val base = "http://127.0.0.1:${socket.localPort}"
    private val worker = kotlin.concurrent.thread(isDaemon = true) { while (!socket.isClosed) runCatching { socket.accept().use(::serve) } }
    override fun close() = socket.close()

    init {
        allowPatch()
        fun f(name: String, type: String, c: JSONObject = JSONObject(), id: String = "%3A" + schema.size) { schema[name] = JSONObject().put("id", id).put("name", name).put("type", type).put(type, c) }
        fun opts(vararg o: String) = JSONObject().put("options", JSONArray(o.map { JSONObject().put("id", "o-$it").put("name", it).put("color", "default") }))
        f("名稱", "title", id = "title"); f("姓名", "rich_text"); f("綽號", "rich_text"); f("Phone", "phone_number"); f("LINE", "url"); f("Instagram", "url"); f("Email", "email"); f("出生年月日", "date"); f("地址", "rich_text")
        f("公司", "multi_select", opts("好日子設計", "晴天咖啡")); f("燈號", "select", opts("🟢", "🔴")); f("會員狀況", "status", opts("新朋友", "老朋友")); f("推薦次數", "number"); f("月收入", "number"); f("身分證字號", "rich_text"); f("吃素", "checkbox")
        f("家人", "relation", JSONObject().put("data_source_id", DB).put("type", "single_property").put("limit", JSONObject.NULL)); f("代表人", "relation", JSONObject().put("data_source_id", DB).put("limit", 1)); f("所屬人", "relation", JSONObject().put("data_source_id", DB))
        f("公司資料", "relation", JSONObject().put("data_source_id", "ds-co")); f("負責人", "people"); f("年齡", "formula"); f("總額", "rollup"); f("建立時間", "created_time"); f("附件", "files"); f("按一下", "button")
        page(1, "陳小明", "Phone" to "0900-000-001", "綽號" to "阿明", "出生年月日" to JSONObject().put("start", "1995-03-05").put("end", JSONObject.NULL), "公司" to names("好日子設計"), "月收入" to 52000, "身分證字號" to "A100000001", "家人" to ids(2))
        page(2, "Mia 林美雅", "Phone" to "0900-000-002"); page(3, "王大華")
        pages["co-1"] = Page("co-1", "ds-co", JSONObject().put("名稱", text("title", "好日子設計有限公司").put("id", "title")))
    }

    fun pid(n: Int) = "00000000-0000-0000-0000-%012d".format(n)
    fun ids(vararg n: Int) = JSONArray(n.map { JSONObject().put("id", pid(it)) })
    fun names(vararg n: String) = JSONArray(n.map { JSONObject().put("name", it) })
    private fun text(type: String, s: String) = JSONObject().put("type", type).put(type, if (s.isEmpty()) JSONArray() else JSONArray().put(plainText(s)))
    private fun plainText(s: String) = JSONObject().put("type", "text").put("text", JSONObject().put("content", s)).put("plain_text", s).put("href", JSONObject.NULL).put("annotations", JSONObject().put("bold", false).put("color", "default"))
    fun page(n: Int, name: String, vararg v: Pair<String, Any>) = blank(pid(n)).also { p ->
        p.props.put("名稱", text("title", name).put("id", "title"))
        v.forEach { (k, x) -> val t = schema.getValue(k).getString("type"); p.props.getJSONObject(k).put(t, if (x is String && t == "rich_text") text(t, x).getJSONArray(t) else x) }
    }
    private fun blank(id: String) = Page(id, DB, JSONObject()).also { p ->
        schema.forEach { (k, s) -> p.props.put(k, empty(s)) }; pages[id] = p
    }
    private fun empty(s: JSONObject): JSONObject {
        val t = s.getString("type")
        val v: Any = when (t) { "title", "rich_text", "multi_select", "relation", "people", "files" -> JSONArray(); "checkbox" -> false; "formula" -> JSONObject().put("type", "number").put("number", 30); "rollup" -> JSONObject().put("type", "number").put("number", 0); "status" -> JSONObject().put("name", "新朋友"); "created_time" -> "2026-01-01T00:00:00.000Z"; "button" -> JSONObject(); else -> JSONObject.NULL }
        return JSONObject().put("id", s.getString("id")).put("type", t).put(t, v)
    }

    private class Bad(val code: Int, val kind: String, val why: String, val extra: JSONObject? = null) : Exception(why)
    private fun need(p: String) { if (p !in powers) throw Bad(403, "restricted_resource", "Insufficient permissions for this endpoint.") }

    private fun serve(s: Socket) {
        val i = s.getInputStream(); val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) { val c = i.read(); if (c < 0) return; head.append(c.toChar()) }
        val lines = head.trim().lines(); val (method, path) = lines[0].split(' ')
        val h = lines.drop(1).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val body = JSONObject(i.readNBytes(h["content-length"]?.toInt() ?: 0).decodeToString().ifEmpty { "{}" }); val what = "$method $path"
        synchronized(log) { log += what to body }; before(what)
        if (dropBefore.isNotEmpty() && what.startsWith(dropBefore)) { dropBefore = ""; return }
        val (code, out) = try {
            if (h["authorization"] != "Bearer ntn_good_token") throw Bad(401, "unauthorized", "API token is invalid.")
            check(h["notion-version"] == "2025-09-03")
            fail.removeFirstOrNull()?.let { throw Bad(it, "service_unavailable", "busy") }
            200 to synchronized(pages) { answer(method, path, body) }
        } catch (e: Bad) { e.code to JSONObject().put("object", "error").put("status", e.code).put("code", e.kind).put("message", e.why).put("additional_data", e.extra) }
        if (dropAfter.isNotEmpty() && what.startsWith(dropAfter)) { dropAfter = ""; return }
        val b = out.toString().toByteArray()
        s.getOutputStream().apply { write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
    }

    private fun answer(method: String, full: String, b: JSONObject): JSONObject {
        val path = full.substringBefore('?'); val q = full.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val seg = path.removePrefix("/v1/").split('/')
        fun page(id: String) = pages.values.firstOrNull { it.id.replace("-", "") == id.replace("-", "") } ?: throw Bad(404, "object_not_found", "Could not find page")
        return when {
            seg[0] == "data_sources" && seg.size == 2 && method == "GET" -> { need("read"); db(seg[1]) }
            seg[0] == "data_sources" && seg.size == 2 && method == "PATCH" -> { need("update"); b.getJSONObject("properties").let { p -> p.keys().forEach { k -> addField(k, p.getJSONObject(k)) } }; db(seg[1]) }
            seg[0] == "data_sources" && seg[2] == "query" -> {
                need("read"); if (seg[1] !in setOf(DB, "ds-co")) throw Bad(404, "object_not_found", "x")
                val f = b.optJSONObject("filter"); if (f != null && f.getString("property") != "title") throw Bad(400, "validation_error", "bad filter")
                val t = f?.getJSONObject("title")
                val all = pages.values.filter { it.db == seg[1] && !it.trashed }.filter { p -> val n = nameOf(p); t == null || (if (t.has("equals")) n == t.getString("equals") else n.contains(t.getString("contains"))) }
                list(all.map(::json), b.optString("start_cursor"), b.optInt("page_size", 100))
            }
            seg[0] == "search" -> { need("read"); list(shared.map { (n, id) -> JSONObject().put("object", "data_source").put("id", id).put("title", JSONArray().put(plainText(n))).put("properties", if (id == DB) JSONObject().apply { schema.forEach { (k, v) -> put(k, v) } } else JSONObject().put("日期", JSONObject())) }, "", 100) }
            seg[0] == "users" -> { need("users"); list(listOf(JSONObject().put("id", "u-1").put("type", "person").put("name", "小編"), JSONObject().put("id", "u-2").put("type", "bot").put("name", "機器人")), "", 100) }
            seg[0] == "pages" && seg.size == 1 && method == "POST" -> {
                need("insert"); if (this.full) throw Bad(403, "restricted_resource", "limit", JSONObject().put("block_limit", 1000))
                if (b.getJSONObject("parent").getString("data_source_id").replace("-", "") != DB.replace("-", "")) throw Bad(404, "object_not_found", "x")
                val p = Page(pid(900 + pages.size), DB, JSONObject()); schema.forEach { (k, s) -> p.props.put(k, empty(s)) }
                write(p, b.getJSONObject("properties")); pages[p.id] = p; json(p)
            }
            seg[0] == "pages" && seg.size == 2 && method == "GET" -> { need("read"); json(page(seg[1])) }
            seg[0] == "pages" && seg.size == 2 && method == "PATCH" -> { need("update"); val p = page(seg[1]); if (b.optBoolean("in_trash")) p.trashed = true else write(p, b.getJSONObject("properties")); p.edited++; json(p) }
            seg[0] == "pages" && seg.size == 4 -> {
                need("read"); val o = page(seg[1]).props.let { ps -> ps.keys().asSequence().map(ps::getJSONObject).firstOrNull { it.getString("id") == seg[3] } } ?: throw Bad(404, "object_not_found", "x"); val t = o.getString("type"); val a = o.getJSONArray(t)
                list((0 until a.length()).map { JSONObject().put("object", "property_item").put("id", seg[3]).put("type", t).put(t, a.getJSONObject(it)) }, q["start_cursor"].orEmpty(), 100)
            }
            path.endsWith("/children") -> list(emptyList(), "", 100)
            else -> throw Bad(404, "object_not_found", full)
        }
    }

    private fun db(id: String): JSONObject { if (id != DB) throw Bad(404, "object_not_found", "x"); return JSONObject().put("object", "data_source").put("id", id).put("properties", JSONObject().apply { schema.forEach { (k, v) -> put(k, v) } }) }

    /** 撞到名稱或代號時，真的會把舊欄位換掉 */
    private fun addField(name: String, def: JSONObject) {
        val type = def.optString("type"); if (def.optJSONObject(type) == null) throw Bad(400, "validation_error", "body failed validation")
        val old = schema.entries.firstOrNull { it.key == name || it.value.getString("id") == name }?.key ?: name
        schema[old] = JSONObject().put("id", schema[old]?.getString("id") ?: "new%40${schema.size}").put("name", old).put("type", type).put(type, def.getJSONObject(type))
        pages.values.filter { it.db == DB }.forEach { it.props.put(old, empty(schema.getValue(old))) }
    }

    private fun write(p: Page, props: JSONObject) = props.keys().forEach { k ->
        fun bad(why: String): Nothing = throw Bad(400, "validation_error", why)
        val s = schema[k] ?: bad("$k is not a property that exists."); val t = s.getString("type"); val v = props.getJSONObject(k)
        if (!v.has(t) || v.length() != 1) bad("$k is expected to be $t.")
        val x = v.get(t); val cur = p.props.getJSONObject(k)
        fun addOption(o: JSONObject) { val n = o.getString("name"); if (',' in n || n.isBlank()) bad("invalid option"); val l = s.getJSONObject(t).optJSONArray("options") ?: JSONArray().also { s.getJSONObject(t).put("options", it) }
            if ((0 until l.length()).none { l.getJSONObject(it).getString("name") == n }) { if (t == "status") bad("no such status"); l.put(JSONObject().put("id", "o-$n").put("name", n)) } }
        when (t) {
            "title", "rich_text" -> cur.put(t, JSONArray().also { out -> (x as JSONArray).each { e -> val c = e.getJSONObject("text").getString("content"); if (c.length > 2000) bad("too long"); out.put(plainText(c)) } })
            "number" -> { if (x != JSONObject.NULL && x !is Number) bad("number"); cur.put(t, x) }
            "checkbox" -> cur.put(t, x as? Boolean ?: bad("boolean"))
            "url", "email", "phone_number" -> { if (x != JSONObject.NULL && (x !is String || x.isEmpty())) bad("$t should be a non-empty string or null"); cur.put(t, x) }
            "select", "status" -> { if (x != JSONObject.NULL) addOption(x as JSONObject); cur.put(t, x) }
            "multi_select" -> { (x as JSONArray).each(::addOption); cur.put(t, x) }
            "date" -> { if (x is JSONObject) listOf("start", "end").filterNot(x::isNull).forEach { if (!Regex("\\d{4}-\\d\\d-\\d\\d(T\\d\\d:\\d\\d:\\d\\d(Z|[+-]\\d\\d:\\d\\d))?").matches(x.getString(it))) bad("date") } else if (x != JSONObject.NULL) bad("date"); cur.put(t, x) }
            "relation", "people" -> cur.put(t, x as JSONArray)
            else -> bad("$t can not be updated")
        }
    }

    fun nameOf(p: Page) = p.props.getJSONObject("名稱").getJSONArray("title").let { a -> (0 until a.length()).joinToString("") { a.getJSONObject(it).getString("plain_text") } }
    private fun json(p: Page) = JSONObject().put("object", "page").put("id", p.id).put("url", "https://app.notion.com/p/${p.id}").put("in_trash", p.trashed).put("last_edited_time", "2026-01-01T00:%02d:00.000Z".format(p.edited)).put("icon", JSONObject.NULL)
        .put("properties", JSONObject(p.props.toString()).also { all -> all.keys().forEach { k -> val o = all.getJSONObject(k); if (o.getString("type") == "relation") { val a = o.getJSONArray("relation"); o.put("has_more", a.length() > 25).put("relation", JSONArray((0 until minOf(25, a.length())).map(a::get))) } } })
    private fun list(all: List<JSONObject>, cursor: String, size: Int): JSONObject {
        val from = cursor.removePrefix("c=").toIntOrNull() ?: 0; val to = minOf(from + size, all.size)
        return JSONObject().put("object", "list").put("results", JSONArray(all.subList(from, to))).put("has_more", to < all.size).put("next_cursor", if (to < all.size) "c=$to" else JSONObject.NULL)
    }

    fun writes() = synchronized(log) { log.filter { it.first.startsWith("PATCH") || it.first == "POST /v1/pages" } }
    fun prop(n: Int, name: String): JSONObject = pages.getValue(pid(n)).props.getJSONObject(name)

    companion object {
        const val DB = "ds-1"
        fun allowPatch() { NotionApi.setMethod = { c, m -> if (m == "PATCH") HttpURLConnection::class.java.getDeclaredField("method").apply { isAccessible = true }.set(c, m) else c.requestMethod = m } }
    }
}
